# Performance Testing & Full-Stack Observability Guideline

A practical system design guide for load testing Java (Spring Boot + DDD) applications, understanding JVM/database internals, and diagnosing bottlenecks across Grafana, Prometheus, Vegeta, MySQL 8, and Redis.

---

## 1. End-to-End Request Lifecycle (What Happens Under the Hood)

When Vegeta sends an HTTP request to your Java backend, it travels through **8 distinct layers** before returning a response:

```text
HTTP Request ──▶ Tomcat/Netty Thread ──▶ DDD Domain/Application Service ──▶ Spring Data / JDBC
                                                                                   │
HTTP Response ◀── Jackson Serialization ◀── MySQL 8 InnoDB Buffer Pool ◀── HikariCP Pool
```

### Layer-by-Layer Breakdown & Bottleneck Clues

| Layer | What It Does & Why It Exists | How to Spot If This Layer Is the Bottleneck |
| :--- | :--- | :--- |
| **1. HTTP Request (Network / OS Kernel)** | Vegeta opens TCP connections over Linux loopback (`lo`) or NIC and sends HTTP bytes. | `TIME_WAIT` sockets exceed `28,000+` or `node_filefd_allocated` hits `ulimit` (`Cannot assign requested address` / `too many open files`). |
| **2. Tomcat / Netty Thread** | Spring Boot's embedded web server accepts the socket and assigns a worker thread (Tomcat default max: `200`) to handle the request. | `tomcat_threads_busy_threads` pins at `200` while CPU is still low—meaning threads are blocked waiting on downstream I/O (DB/Redis). |
| **3. DDD Domain / Application Service** | Orchestrates business rules, loads Aggregates/Entities, enforces invariants, and coordinates repositories/caches. | High `process_cpu_usage` with low DB/Redis activity (heavy in-memory computation, complex loops, or lock contention). |
| **4. Spring Data / JDBC** | Translates repository method calls into parameterized SQL statements, binds parameters, and maps `ResultSet` rows back into Java objects. | High allocation rate in JVM Eden space (`jvm_memory_used_bytes`) when fetching huge result sets or N+1 queries. |
| **5. HikariCP Connection Pool** | Reuses open TCP database connections (default max: `10`) because opening a fresh MySQL TCP + auth handshake per request takes `~5–20ms`. | `hikaricp_connections_active` pins at `10` AND `hikaricp_connections_pending > 0`. Java threads are stuck waiting in line for a free DB connection. |
| **6. MySQL 8 InnoDB Buffer Pool** | MySQL's in-memory RAM cache that stores table data and B-Tree index pages so reads don't touch slow physical SSD disks. | `Innodb_buffer_pool_reads` (physical disk reads) spikes, `Threads_running > 20`, or slow queries appear. |
| **7. Jackson JSON Serialization** | Converts your Java DTO/Entity graph into a UTF-8 JSON byte array (`ObjectMapper`) to write to the HTTP response stream. | High CPU usage (`process_cpu_usage`) + frequent Young Gen GC pauses (`0.5s` sawtooth ticks) when serializing large nested JSON payloads. |
| **8. HTTP Response** | Writes the serialized bytes and HTTP `200 OK` headers back over the TCP socket to Vegeta. | High outbound bandwidth (`instantaneous_output_kbps` or `Bytes In` on Vegeta) saturating network interface limits. |

> **Why this flow matters:** Every latency spike in Vegeta is caused by **one** of these 8 layers queuing up. By checking metrics from right-to-left (Database/Cache → Connection Pool → JVM/Threads → OS Network), a Staff Engineer isolates the exact bottleneck in minutes instead of guessing.

---

## 2. Why & How to Warm Up the JVM Before Benchmarking

Never measure Java performance on a cold start. Unlike Go or C++ (which compile ahead-of-time to native machine code), the JVM uses **Tiered Just-In-Time (JIT) Compilation** and lazy resource initialization:

1. **Bytecode Interpretation → C1 → C2 Native Compilation:** Java starts by interpreting bytecode slowly. After ~10,000+ method invocations, the **C2 JIT Compiler** wakes up on background CPU threads to compile hot paths (Controllers, Services, Jackson serializers) into native CPU machine code—causing a temporary `50ms–300ms` latency spike around `t = 10s–15s`.
2. **Lazy Connection Pool Initialization:** **HikariCP** and **Lettuce/Redisson** open sockets on demand; the first wave of concurrent requests pays the TCP handshake cost.
3. **Database Buffer Pool Loading:** **MySQL 8** loads table index pages from disk into the **InnoDB Buffer Pool** on first access.

---

## 3. Standard RPS Numbers & Benchmark Methodology

### Is There a "Standard" RPS Number?
**No.** There is no universal RPS number (like `1,000` or `10,000 RPS`) that defines a "good" system—it depends entirely on hardware cores, query complexity, and business traffic. Instead, engineers run **four structured test phases** to discover their system's exact limits:

| Test Type | Target Load | Duration | Goal |
| :--- | :--- | :--- | :--- |
| **1. Baseline Test** | Low (`100 – 500 RPS`) | `30s` | Measure minimum possible latency (`p50`) with zero queueing. |
| **2. Target Load Test** | Expected peak traffic (e.g., `1,000 RPS`) | `30s – 60s` | Verify SLA compliance (`p95`/`p99` latency and `0%` errors) at normal peak load. |
| **3. Stress / Saturation Test** | Step up (`1k → 2k → 4k → 6k+ RPS`) | `30s` per step | Find the **breaking point ("knee of the curve")** where throughput stops rising and latency/errors spike. |
| **4. Soak / Endurance Test** | `70%–80%` of max capacity | `15 – 60 mins` | Detect slow memory leaks, connection leaks, or gradual Old-Gen GC degradation. |

### How Many Runs Before Drawing Conclusions?
1. **Run 1 Warm-Up Pass** (discarded).
2. **Run 3 Measured Iterations** at the exact same RPS and duration (`30s–60s` each) with a `5–10s` cooldown between runs.
3. **Use the Median Run (2nd best of 3)** for your conclusion—and check that `p50` and `p95` stay within `±10%` across all 3 runs. If results swing wildly (`> 30%` variance), background OS tasks, GC pauses, or CPU thermal throttling are interfering.

---

## 4. Staff-Engineer Metric Triage Order

When reading Vegeta or Grafana results, always inspect metrics in this strict priority order:

1. **Correctness (`Success Ratio` & `5xx` Errors):** Must be `100.00%` (`0` errors). Fast failures produce artificially low latency numbers.
2. **Tail Latency (`p99` & `p95`):** Averages (`mean`) hide outages. Always judge user experience by `p95` and `p99`.
3. **Latency Consistency (`p99 / p50` Ratio):** Healthy warm services sit under **`5x–10x`**. Ratios `> 20x` indicate GC pauses, lock contention, or pool queueing.
4. **Throughput vs. Target Rate:** Actual throughput must match configured RPS (`~99.9%+` efficiency). When throughput flattens below target rate, the server is saturated.

---

## 5. Full-Stack Grafana & System Metrics Checklist

Monitor all four infrastructure layers in Grafana (`http://localhost:3000`, refresh `5s`) during load tests to isolate bottlenecks.

### Layer A: Spring Boot 3.x & JVM Dashboard (`Grafana ID: 19004`)

| Metric / Panel | What It Measures | Healthy Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **HTTP Request Rate (`http_server_requests_seconds_count`)** | Incoming requests/sec handled by Spring MVC. | Matches Vegeta's `-rate` cleanly (`~100%` efficiency). |
| **HTTP Duration (`p95` / `p99` / `max`)** | Tail latency of the slowest 5% and 1% of requests. | **Cached:** `2ms–15ms` \| **Uncached PK DB:** `5ms–30ms`. **Warning:** `> 200ms` signals GC pauses or thread/pool queueing. |
| **HTTP Error Rate (`status="5xx"`)** | Failed server responses under load. | Must stay at **`0%`**. Spikes indicate pool timeouts or unhandled exceptions. |
| **Tomcat Threads (`tomcat_threads_busy_threads` vs. `max`)** | Active worker threads (default max: `200`). | **Healthy:** `< 150` busy. **Bottleneck:** Pinned at `200` means requests are queued waiting on slow DB/network I/O. |
| **JVM Heap Memory (`jvm_memory_used_bytes`)** | Memory used by Eden, Survivor, and Old Gen spaces. | Smooth **"sawtooth"** wave (rises during allocation, drops on Minor GC). Steady upward trend after GC = memory leak. |
| **JVM GC Pause Duration (`jvm_gc_pause_seconds`)** | Stop-the-world pauses caused by object allocation. | **Healthy:** `< 10ms` occasional Minor GC ticks. **Warning:** Frequent pauses `> 50–100ms` directly inflate `p99` latency. |
| **HikariCP Active (`hikaricp_connections_active`)** | Active JDBC connections checked out (default max: `10`). | **Cached:** `0` \| **Uncached:** `1–8` (via Little's Law: `RPS × DB_Latency_Sec`). Pinned at `10` = DB bottleneck. |
| **HikariCP Pending (`hikaricp_connections_pending`)** | Threads blocked waiting for a free MySQL connection. | Must stay **`0`**. Any value `> 0` means MySQL is slower than incoming traffic. |
| **Process CPU Usage (`process_cpu_usage`)** | CPU consumed by the Java process. | High CPU (`> 80%`) with low DB load points to Jackson JSON serialization or heavy CPU logic. |

### Layer B: MySQL 8 Overview Dashboard (`Grafana ID: 7362` via `mysqld-exporter`)

| Metric / Panel | What It Measures | Healthy Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **Queries Per Second (`mysql_global_status_questions`)** | Total SQL statements executed per second. | **Cached:** `0–2 QPS` \| **Uncached:** Matches HTTP RPS (`~1,000 QPS`). |
| **Threads Running (`mysql_global_status_threads_running`)** | SQL queries actively executing right now. | **Healthy:** `1–4` running. **Bottleneck:** `> 20` running indicates slow queries, missing indexes, or row lock contention. |
| **InnoDB Buffer Pool Hit Ratio** | % of reads served from MySQL RAM vs. physical disk. | Must stay **`> 99%`** for hot datasets. Drops below `95%` mean queries are hitting slow SSD disk I/O. |
| **Slow Queries (`mysql_global_status_slow_queries`)** | Queries exceeding `long_query_time`. | Must remain **`0`** during load tests. |
| **Aborted Connects / Clients** | Dropped or rejected database connections. | Must remain **`0`**. Increases if HikariCP times out or `max_connections` (`151`) is exceeded. |

### Layer C: Redis Cache Layer (`Grafana ID: 763` / `11835` via `redis_exporter`)

| Metric / Panel | What It Measures | Healthy Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **Cache Hit Ratio (`hits / (hits + misses)`)** | % of `GET` calls served from Redis RAM. | **`> 99%`** after warm-up. Low ratio indicates wrong cache key generation or premature TTL expiry. |
| **Ops Per Second (`instantaneous_ops_per_sec`)** | Redis commands (`GET`, `SET`, `EVAL`) per second. | Scales `1:1` with cached HTTP RPS (`1,000 HTTP RPS ≈ 1,000 Redis ops/s`). |
| **Evicted Keys (`evicted_keys`)** | Keys forcefully deleted because `maxmemory` was hit. | Must stay **`0`**. Non-zero means Redis ran out of RAM and is dropping active cache entries. |
| **Network Output (`instantaneous_output_kbps`)** | Bandwidth sending cached JSON payloads to Java. | Large cached payloads at `5,000+ RPS` can saturate loopback network bandwidth. |

### Layer D: Host OS Metrics (`Node Exporter Full` — `Grafana ID: 1860`)

| Metric / Panel | What It Measures | Healthy Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **CPU Busy % (`User` / `System` / `IOWait`)** | Overall Linux CPU utilization across all cores. | **User:** Java + MySQL + Vegeta \| **System:** Kernel TCP/network \| **IOWait:** Disk wait (must stay `< 5%`). |
| **System Load Average (`1m` / `5m`)** | Runnable + uninterruptible processes waiting for CPU/disk. | Should stay below your total CPU core count. Higher values mean CPU core starvation. |
| **TCP `TIME_WAIT` Sockets (`node_sockstat_TCP_tw`)** | Closed TCP sockets waiting for kernel port reuse. | **Critical:** If `TIME_WAIT` exceeds `28,000+`, Linux runs out of ephemeral ports (`Cannot assign requested address`). |
| **Open File Descriptors (`node_filefd_allocated`)** | Kernel-wide open files and network sockets. | Confirms `ulimit -n 65535` is preventing `"too many open files"` errors at high concurrency. |
| **Disk I/O Utilization** | Read/write saturation on database/log volumes. | Near **`0%`** when data fits in InnoDB Buffer Pool / Redis RAM; spikes indicate uncached disk scans or heavy writes. |

performance-testing-architecture-guideline.md
Displaying performance-testing-architecture-guideline.md.