## Full-Stack Grafana & System Metrics Checklist (During Load Tests)

When scaling up Vegeta or k6 traffic, monitor all four infrastructure layers in Grafana (`http://localhost:3000`, refresh `5s`) to identify which component hits its bottleneck first.

---

### 1. Spring Boot 3.x & JVM Dashboard (`ID: 19004`)
Measures your Java application's throughput ceiling, thread saturation, garbage collection pressure, and connection pools.

| Metric / Panel Name | What It Measures | Healthy Cached Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **HTTP Request Rate (`http_server_requests_seconds_count`)** | Incoming requests/sec handled by Spring MVC. | Should match Vegeta's `-rate` or k6's target RPS cleanly. |
| **HTTP Request Duration (`p95` / `p99` / `max`)** | Tail latency experienced by the slowest 5% and 1% of users. | **Healthy:** `2ms – 15ms` on L2 cache hit. **Warning:** `> 200ms` indicates thread queuing or GC pauses. |
| **HTTP Error Rate (`status="5xx"` / `4xx`)** | Failed HTTP responses under load. | Must stay at **`0%`**. Spikes indicate connection timeouts or pool exhaustion. |
| **Tomcat Threads (`tomcat_threads_busy_threads` vs. `config_max`)** | Active worker threads processing HTTP requests (default max: `200`). | **Healthy:** `< 150` busy. **Bottleneck:** Pinned at `200` means incoming requests are waiting in the queue. |
| **JVM Heap Memory Used (`jvm_memory_used_bytes`)** | Memory consumed by Eden, Survivor, and Old Gen spaces. | Should form a smooth "sawtooth" pattern. A steady climb toward 100% signals a memory leak. |
| **JVM GC Pause Duration (`jvm_gc_pause_seconds`)** | Stop-the-world Garbage Collection pauses caused by rapid DTO/JSON allocation. | **Healthy:** `< 20ms` occasional pauses. **Warning:** Frequent pauses `> 100ms` cause sudden p99 latency spikes. |
| **HikariCP Active Connections (`hikaricp_connections_active`)** | Active JDBC connections checked out to query MySQL (default max: `10`). | **Proves Redis Cache Works:** Stays at **`0`** during 1,000+ RPS. Spiking to `10` means cache misses are hitting MySQL. |
| **HikariCP Pending Threads (`hikaricp_connections_pending`)** | Threads blocked waiting for a free MySQL connection. | Must be **`0`**. Any value `> 0` means MySQL is overloaded and bottlenecking Java threads. |
| **Process CPU Usage (`process_cpu_usage`)** | CPU consumed specifically by the `ddd-start` JVM process. | Shows how much CPU JSON serialization (`ObjectMapper`) and Tomcat are burning. |

---

### 2. MySQL Overview Dashboard (`ID: 7362` via `mysqld-exporter`)
Proves whether your Redis L2 cache is successfully shielding MySQL from read traffic, or if a cache stampede is hitting the database.

| Metric / Panel Name | What It Measures | Healthy Cached Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **MySQL Queries / Questions Per Second (`mysql_global_status_questions`)** | Total SQL queries executed per second by MySQL. | **Proves DB Offloading:** Flat near **`0–2 QPS`** during cached load tests. Spikes on `FLUSHDB` cache miss. |
| **Threads Connected vs. Threads Running (`mysql_global_status_threads_running`)** | Active SQL queries executing concurrently right now. | **Healthy:** `1–2` threads running. **Bottleneck:** `> 20` running threads indicates slow queries or lock contention. |
| **InnoDB Buffer Pool Hit Ratio** | Percentage of reads served from MySQL RAM vs. physical disk. | Should stay **`> 99%`** when uncached queries hit MySQL. |
| **InnoDB Row Operations (Reads / Inserts / Updates)** | Rows read or modified per second inside InnoDB tables. | Should stay **`0 rows/s`** during L2 Redis cache hits. |
| **Slow Queries (`mysql_global_status_slow_queries`)** | Queries exceeding `long_query_time`. | Must remain **`0`** (no growth during load tests). |
| **Aborted Connects / Clients** | Failed or dropped database connections. | Must remain **`0`**. Increases if HikariCP times out or `max_connections` is reached. |

---

### 3. Redis Cache & Concurrency Layer (Grafana Redis `ID: 763` / `11835` or `redis-cli`)
Monitors cache hit efficiency, command throughput, memory growth, and network saturation on `pre-event-redis` (`port 6319`).

*(Tip: If you add `oliver006/redis_exporter` to `docker-compose-dev.yml`, import Grafana Dashboard **`ID: 763`** or **`11835`**. Otherwise, monitor live via `docker exec -it pre-event-redis redis-cli INFO stats`.)*

| Metric / Panel Name | What It Measures | Healthy Cached Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **Cache Hit Ratio (`keyspace_hits / (keyspace_hits + keyspace_misses)`)** | Percentage of Redis `GET` calls that found the cached key. | **Healthy:** **`> 99%`** after the 1st warm-up request. Low ratio means wrong key format or premature TTL expiration. |
| **Commands / Operations Per Second (`instantaneous_ops_per_sec`)** | Total Redis commands (`GET`, `SET`, `EVAL` for Redisson locks) per second. | Should scale linearly with your HTTP RPS (e.g., `1,000 HTTP RPS` ➔ `~1,000 Redis ops/s`). |
| **Connected Clients (`connected_clients`)** | Open TCP connections from Spring Boot (`Lettuce` + `Redisson` pools). | Should stay steady (e.g., `15–60` connections) without climbing endlessly. |
| **Used Memory (`used_memory_human`)** | Total RAM consumed by cached JSON objects in Redis. | Ensures cached `TicketDetail` payloads fit comfortably within memory limits. |
| **Evicted Keys (`evicted_keys`)** | Keys forcefully deleted by Redis because `maxmemory` was reached. | Must stay **`0`**. Non-zero means Redis ran out of RAM and is dropping hot cache items. |
| **Network Input / Output (`instantaneous_input_kbps` / `output_kbps`)** | Bandwidth used transferring serialized JSON payloads from Redis to Java. | Large JSON entities at 5,000+ RPS can saturate loopback network bandwidth before Redis CPU maxes out. |

---

### 4. Host System Metrics (`Node Exporter Full` — `ID: 1860`)
Measures your underlying Ubuntu OS and hardware limits to ensure your laptop/server isn't bottlenecked before your code is.

| Metric / Panel Name | What It Measures | Healthy Cached Behavior vs. Bottleneck Warning |
| :--- | :--- | :--- |
| **CPU Busy % (User / System / IOWait)** | Overall Ubuntu CPU utilization across all cores. | **User %** = Java + Vegeta/k6; **System %** = Kernel network/socket processing; **IOWait %** = Disk bottleneck (should stay `< 5%`). |
| **System Load Average (`1m` / `5m` / `15m`)** | Number of processes running or waiting for CPU/disk. | **Healthy:** Below your CPU core count (e.g., `< 12` on a 12-core machine). Higher values mean CPU queuing. |
| **Memory Available / Page Cache** | Free host RAM available across Docker containers + JVM + load generator. | Ensure free RAM never drops near `0` (which triggers Linux Swap or OOM-killer). |
| **Network Traffic (`Receive` / `Transmit` bytes/sec)** | Loopback (`lo`) and network interface throughput. | Verifies high-RPS JSON traffic isn't hitting bandwidth caps. |
| **TCP Sockets (`CurrEstab` & `TCP_tw` / `TIME_WAIT`)** | Active established connections and closed sockets waiting for kernel cleanup. | **Critical Load-Test Metric:** If `TIME_WAIT` climbs past `28,000+`, Ubuntu can run out of ephemeral ports (`Cannot assign requested address`). |
| **Open File Descriptors (`node_filefd_allocated`)** | Kernel-wide open files and network sockets. | Confirms `ulimit -n 65535` is preventing `"too many open files"` errors. |
| **Disk I/O Utilization & Latency** | Read/write throughput on disk volumes (`db_data`, `redis_data`). | Should stay near **`0%`** during cached reads; spikes only during uncached MySQL queries or Redis AOF flushes. |
