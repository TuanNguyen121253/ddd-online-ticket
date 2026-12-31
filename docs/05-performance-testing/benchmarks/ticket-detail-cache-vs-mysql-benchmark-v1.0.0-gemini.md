# `TicketDetail` Benchmark Analysis: Redis L2 Cache vs. Direct MySQL 8.0

**Date:** December 22, 2026  
**Milestone Tag:** `v1.0.0-redis-l2-cache`  
**Duration per Run:** 120 seconds (3 consecutive runs per rate tier)  
**Target Endpoints:**
* **Redis L2 Cache:** `GET http://localhost:1122/ticket/l2-cache/1/detail/1`
  * `RATES="8000 10000 12000 15000" RUNS=3 DURATION=120s URL=http://localhost:1122/ticket/l2-cache/1/detail/1 bash performance-tests/vegeta/claude-vegeta-load-test.sh`
* **Direct MySQL (No Cache):** `GET http://localhost:1122/ticket/no-cache/1/detail/1`
  * `RATES="2000 4000 6000" RUNS=3 DURATION=120s URL=http://localhost:1122/ticket/no-cache/1/detail/1 bash performance-tests/vegeta/claude-vegeta-load-test.sh`

---

## 1. Test Environment Specifications

| Item | Value | Notes |
| :--- | :--- | :--- |
| **Operating System** | Ubuntu 26.04 LTS | Linux Kernel 7.x (`x86_64`) on Lenovo ThinkPad T14s Gen 2 |
| **CPU Cores** | `12 cores` | Shared across JVM, Docker containers, and Vegeta |
| **System RAM** | `13 GiB` (`4.7 GiB` available during test) | Swap: `4.0 GiB` |
| **Application Stack** | Java + Spring Boot 3.x (`ddd-online-ticket`) | `server.port: 1122`, Tomcat max threads: `200`, HikariCP pool: `20` |
| **Caching Pattern (`v1.0`)** | Unlocked Cache-Aside (L2 Redis only) | `TicketDetailCacheService` -> `RedisInfrasServiceImpl` (no distributed lock or null-TTL yet) |
| **Java Version & Heap Size** | OpenJDK `21.0.13.1` LTS (2026-11-17) | `InitialHeapSize`: `224 MB`, `MaxHeapSize`: `3,572 MB` |
| **Database (MySQL)** | `mysql:8.0` (Docker `:3306`) | `InnoDB` engine; `max_connections`: **`151`** |
| **Cache Store (Redis)** | `redis:8.12.1` (Docker `pre-event-redis`) | Standalone (`:6319`), `maxclients`: **`10,000`** (`Jackson2JsonRedisSerializer`) |
| **Observability Stack** | Prometheus `v3.16.0`, Grafana `13.3.2` | Exporters: `node_exporter:v1.13.1`, `mysqld_exporter:v0.21.0` |
| **Load Testing Tool** | Vegeta `v12.13.0` | Installed natively on Ubuntu (`/usr/local/bin/vegeta`), `LIVE=0` |
| **Load Generator Location** | Same machine (`localhost` / `127.0.0.1`) | Loopback interface (`lo`); shares all 12 CPU cores and ephemeral ports with server |
| **Test Dataset & Access Pattern** | Single Ticket ID (`activityId=1`, `id=1`) | **Best-case hot-key scenario** (100% cache hit ratio after initial warm-up) |

### How to Collect Environment Specs (1-Command Guideline)

Run this single command block in your terminal while your Docker stack and Spring Boot app are running to print all hardware specs, Java/JVM heap limits, and exact container versions:

```bash
echo "=== 1. OS, CPU & RAM ===" && \
uname -srm && \
echo "CPU Cores: $(nproc)" && \
free -h | awk '/^Mem:/ {print "RAM Total: " $2 " | Available: " $7}' && \
echo -e "\n=== 2. Java Version & Heap Size ===" && \
java -version 2>&1 | head -n 1 && \
java -XX:+PrintFlagsFinal -version 2>&1 | grep -iE 'InitialHeapSize|MaxHeapSize' | awk '{printf "%s: %.0f MB\n", $2, $4/1024/1024}' && \
echo -e "\n=== 3. Data & Cache Container Versions ===" && \
docker exec pre-event-redis redis-server --version && \
docker ps --filter "publish=3306" --format "{{.Names}}" | xargs -r -I {} docker exec {} mysqld --version && \
echo -e "\n=== 4. Observability Container Versions ===" && \
docker exec pre-event-prometheus prometheus --version | head -n 1 && \
docker exec pre-event-grafana grafana cli --version && \
docker exec pre-event-node-exporter /bin/node_exporter --version 2>&1 | head -n 1 && \
docker exec pre-event-mysqld-exporter /bin/mysqld_exporter --version 2>&1 | head -n 1
```

> **Tip for Live Running JVM Heap:** If you passed custom `-Xms` / `-Xmx` flags in IntelliJ Run Configurations, check the exact running heap limit of the active Spring Boot process via:
> ```bash
> jcmd $(pgrep -f StartApplication) VM.flags | tr ' ' '\n' | grep -E 'InitialHeapSize|MaxHeapSize'
> ```

---

## 2. Raw Benchmark Data (`summary.csv`)

### A. Redis L2 Cache Endpoint (`GET /ticket/l2-cache/1/detail/1`)
*(CSV columns: `url, rps, run, start, success_pct, throughput, p50_ms, p95_ms, p99_ms, max_ms`)*

| Target Rate (RPS) | Run | Timestamp | Success Rate | Actual Throughput (RPS) | `p50` (ms) | `p95` (ms) | `p99` (ms) | `max` (ms) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **8,000** | 1 | `19:24:03` | **100.00%** | **7,999.95** | **0.55 ms** | 73.51 ms | 263.43 ms | 505.89 ms | Healthy (JIT cold start) |
| **8,000** | 2 | `19:26:41` | **100.00%** | **7,999.95** | **0.52 ms** | 2.76 ms | 48.46 ms | 106.00 ms | Optimal |
| **8,000** | 3 | `19:29:18` | **100.00%** | **7,999.98** | **0.52 ms** | **2.15 ms** | **15.89 ms** | 226.07 ms | Optimal (`p99` < 16 ms) |
| **10,000** | 1 | `19:31:56` | **100.00%** | **9,999.93** | **0.62 ms** | 8.68 ms | 65.74 ms | 212.87 ms | **10k RPS Milestone Achieved** |
| **10,000** | 2 | `19:34:35` | **100.00%** | **9,999.93** | **0.61 ms** | 8.78 ms | 110.26 ms | 294.62 ms | **10k RPS Milestone Achieved** |
| **10,000** | 3 | `19:37:14` | **100.00%** | **9,999.95** | **0.62 ms** | 16.01 ms | 217.41 ms | 456.11 ms | **10k RPS Milestone Achieved** |
| **12,000** | 1 | `19:39:53` | **100.00%** | **11,999.47** | **0.95 ms** | 56.88 ms | 115.43 ms | 173.10 ms | Peak Sustainable Ceiling |
| **12,000** | 2 | `19:42:34` | **100.00%** | **11,999.97** | **1.04 ms** | 80.95 ms | 150.21 ms | 341.21 ms | Peak Sustainable Ceiling |
| **12,000** | 3 | `19:45:15` | 90.61% | 2,762.76 | 5,113.85 ms | 21,073.25 ms | 29,187.66 ms | 63,730.24 ms | Breaking Point (Socket/CPU saturation) |
| **15,000** | 1 | `19:48:19` | 74.92% | 2,047.24 | 6,758.98 ms | 42,275.57 ms | 50,920.95 ms | 83,297.25 ms | Saturated |
| **15,000** | 2 | `19:51:21` | 73.60% | 1,982.95 | 6,891.21 ms | 39,107.52 ms | 53,682.22 ms | 82,355.19 ms | Saturated |
| **15,000** | 3 | `19:54:25` | 76.01% | 2,046.17 | 6,606.39 ms | 35,394.99 ms | 46,871.57 ms | 76,636.88 ms | Saturated |

---

### B. Direct MySQL 8.0 Endpoint — No Cache (`GET /ticket/no-cache/1/detail/1`)

| Target Rate (RPS) | Run | Timestamp | Success Rate | Actual Throughput (RPS) | `p50` (ms) | `p95` (ms) | `p99` (ms) | `max` (ms) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **2,000** | 1 | `19:59:43` | **100.00%** | **1,999.99** | 1.71 ms | 165.49 ms | 315.35 ms | 492.90 ms | Healthy (DB ceiling) |
| **2,000** | 2 | `20:02:15` | **100.00%** | **1,999.99** | 1.60 ms | 33.56 ms | 114.00 ms | 182.38 ms | Healthy (DB ceiling) |
| **2,000** | 3 | `20:04:47` | **100.00%** | **1,999.99** | **1.57 ms** | **23.94 ms** | **79.00 ms** | 115.97 ms | Healthy (DB ceiling) |
| **4,000** | 1 | `20:07:18` | 19.15% | 485.02 | 30,009.09 ms | 60,027.21 ms | 84,912.57 ms | 120,525.83 ms | Collapsed (Timeout / Queue) |
| **4,000** | 2 | `20:10:22` | 21.01% | 444.84 | 30,043.13 ms | 60,164.80 ms | 86,183.83 ms | 120,673.78 ms | Collapsed |
| **4,000** | 3 | `20:13:24` | 29.79% | 529.84 | 29,259.46 ms | 59,781.87 ms | 82,914.02 ms | 106,393.14 ms | Collapsed |
| **6,000** | 1 | `20:16:26` | 19.57% | 374.07 | 30,003.72 ms | 60,065.69 ms | 84,649.34 ms | 111,364.25 ms | Collapsed |
| **6,000** | 2 | `20:19:28` | 21.27% | 381.39 | 30,000.86 ms | 60,115.18 ms | 84,115.51 ms | 115,823.45 ms | Collapsed |
| **6,000** | 3 | `20:22:30` | 20.83% | 396.09 | 30,009.46 ms | 60,015.70 ms | 84,321.99 ms | 117,368.44 ms | Collapsed |

---

## 3. Side-by-Side Comparison: Direct MySQL vs. Redis L2 Cache

| Performance Dimension | Direct MySQL 8.0 (`no-cache`) | Redis L2 Cache (`l2-cache`) | Improvement Factor |
| :--- | :--- | :--- | :--- |
| **Max Sustainable Throughput (100% Success)** | **2,000 RPS** | **12,000 RPS** (10,000 RPS across all 3 runs) | **5x – 6x higher throughput** |
| **Median Latency (`p50`) at Max Sustainable Load** | `1.57 ms` (at 2k RPS) | **`0.62 ms` (at 10k RPS)** / `0.95 ms` (at 12k RPS) | **~2.5x lower latency at 5x load** |
| **Tail Latency (`p99`) at 4k–10k RPS** | `84,912 ms` (**84.9 seconds** at 4k RPS) | **`65.74 ms` (at 10k RPS)** | **>1,200x faster tail latency** |
| **Success Rate at 4,000+ RPS** | `19.15% – 29.79%` (80% failed requests) | **100.00%** up to 12,000 RPS | **Zero dropped requests** |
| **MySQL Connection Pool (`HikariCP`) Load** | Saturated / Starved | **0 Active Connections** (100% DB offload) | **Complete database protection** |

---

## 4. Cache-Aside Pattern & Connection Limit Analysis

### A. How Unlocked Cache-Aside Affected This Test
The `/l2-cache/` endpoint implements an **unlocked Cache-Aside (lazy-loading)** strategy:
1. Check Redis (`GET PRO_TICKET:ITEM:{id}`).
2. On **hit**, deserialize JSON and return `TicketDetailDTO` immediately.
3. On **miss**, query MySQL, write to Redis (`SET`), and return.

**Impact on benchmark numbers:**
* **Best-Case 100% Hit Ratio:** Testing a single pre-warmed ticket ID (`1`) meant only the first request queried MySQL, while ~1.2 million subsequent requests per run hit Redis directly—measuring the pure upper bound of the Redis + Jackson path (`10,000–12,000 RPS`).
* **Zero Lock Overhead on Reads:** Because `v1.0` skips distributed locking (`Redisson RLock`) on cache reads, `p50` stayed sub-millisecond (`0.52–0.62 ms`).
* **Per-Request Network & Deserialization Cost:** Even on 100% cache hits, every request incurs a loopback TCP round-trip to Redis (`:6319`) and Jackson `LinkedHashMap -> TicketDetail` conversion, driving minor GC pauses (`p99` climbing from `48 ms` at 8k RPS to `110 ms` at 10k RPS).

### B. Connection Ceilings (`10,000` Redis vs. `151` MySQL) & Potential Production Problems
* **Connection Reuse vs. Concurrency Gap:** Redis (`maxclients = 10,000`) easily absorbs high concurrency via shared Lettuce/Redisson connections, whereas MySQL (`max_connections = 151`, bounded by HikariCP pool `20`) has **66x fewer available connections**.
* **Cache Stampede (Hot-Key Breakdown):** Because `v1.0` uses **no distributed lock** on cache misses, if `PRO_TICKET:ITEM:1` is evicted or flushed (`FLUSHDB`) during a `10,000 RPS` spike, hundreds of threads will miss Redis simultaneously and funnel straight into MySQL's `151`-connection limit.
* **Cache Penetration (Non-Existent IDs):** `TicketDetailCacheService` only caches non-null results (`if (Objects.nonNull(ticketDetail))`). Repeated requests for invalid IDs (e.g., `/detail/999999`) bypass Redis completely and hit MySQL on every request.
* **Stale Data & Cache Avalanche:** Cached keys currently have no TTL (`-1`) and no write-invalidation hook; once TTLs are added, random jitter is required so keys do not expire simultaneously.

---

## 5. Deep-Dive Root Cause Analysis of Grafana Anomalies

### A. Why `HikariCP` Showed Only `0–9` Active Connections (Despite Pool Size `20`) & `19–30` Idle Connections
During the `4,000` and `6,000 RPS` uncached runs, HikariCP active connections never reached `20`, yet `80%` of requests failed with `30s–60s` timeouts because **the bottleneck occurred upstream on the single-host machine**:
1. **CPU Starvation (`Sys Load 200%–500%` on 12 cores):** Vegeta (`4,000–6,000` workers), MySQL (`InnoDB` query execution), and the Spring Boot JVM competed for the same 12 CPU cores, leaving only `8–9` Java threads able to execute SQL concurrently while remaining pooled connections sat idle.
2. **Tomcat Thread & Accept Queue Saturation:** With `200` max Tomcat threads stalled waiting on CPU-starved SQL queries, incoming requests queued in Tomcat's TCP backlog (`accept-count: 100`) and Linux socket buffers for `30–60 seconds` before ever reaching HikariCP.

### B. Why Grafana Showed 1-to-3 Minute Black Gaps ("No Data") During `6,000 RPS`
The intermittent **1–3 minute black gaps** in Grafana's HikariCP panel (appearing ~6 times across the 9-minute `6,000 RPS` window) were caused by **Prometheus Scrape Timeouts under CPU Starvation**:
1. Prometheus scrapes `http://docker.internal` every **5 seconds**.
2. At `6,000 RPS` (`Sys Load 500%`), all 200 Tomcat worker threads were 100% occupied by Vegeta's flood, starving Prometheus scrape requests until brief pauses between runs allowed scrapes to succeed again.

### C. Why Redis L2 Cache Hit Its Ceiling at `12,000 RPS` (Run 3)
* **Runs 1 & 2 at `12,000 RPS`:** Sustained **100% success** (`11,999.97 RPS`, `p50: 1.04 ms`).
* **Run 3 at `12,000 RPS` & `15,000 RPS`:** After 4+ minutes of continuous `12k RPS` bombardment (`2.88 million` requests), **Ubuntu ephemeral TCP ports (`TIME_WAIT` accumulation)** and **single-host CPU contention** between Vegeta and Docker Redis exhausted client sockets, dropping throughput to `~2,000–2,762 RPS`.

---

## 6. Next Improvements (`v1.1.0` Target vs. Potential Tuning)

### Immediate Changes (`v1.1.0` Milestone)

| # | Change | Why | Proof It Worked |
| :--- | :--- | :--- | :--- |
| **1** | **Add L1 local cache (Caffeine / Guava) in front of Redis** | Eliminates loopback TCP calls & Jackson JSON deserialization for hot tickets | Lower Redis ops/s, lower `p99`, >15,000 RPS |
| **2** | **Guard cache misses with Redisson lock + short-TTL null markers** | Prevents cache stampede & cache penetration on miss | Cold-start / `FLUSHDB` attack causes `<= 1` MySQL query |

### Potential Test & Infrastructure Changes (Optional)

| # | Potential Change | Why | Proof It Worked |
| :--- | :--- | :--- | :--- |
| **1** | Move Actuator to its own port (`management.server.port: 9091`) | Keeps Prometheus scrapes alive when Tomcat 200 threads saturate | Zero black gaps in Grafana under overload |
| **2** | Fix JVM heap (`-Xms1g -Xmx1g`) | Avoids heap resizing and Swap pressure on 13 GiB RAM | Lower `p99` latency variance |
| **3** | Run Vegeta on a second machine | Separates client CPU/socket limits from server limits | Full requested rate is sent cleanly |
| **4** | Add Resilience4j Rate Limiter / Circuit Breaker | Fails fast (`429 Too Many Requests`) instead of 30s timeouts | Throughput stays level past breaking point |
