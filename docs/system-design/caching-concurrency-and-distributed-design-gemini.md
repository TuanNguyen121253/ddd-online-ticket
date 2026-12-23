# High-Concurrency & Distributed System Design (`ddd-online-ticket`)

**Milestone:** `v1.0-redis-l2-cache` (10,000+ RPS Sustained Read Throughput)  
**Purpose:** Architectural blueprint explaining why caching and distributed concurrency primitives are required, how our middleware stack solves specific failure modes, and the roadmap for multi-level caching and distributed scaling.

---

## 1. Why Caching Is Mandatory: The Database Bottleneck

Relational databases like **MySQL 8.0** guarantee ACID durability via disk I/O, B-Tree index traversal, row/page locks, and connection pooling (`HikariCP`). Under flash-sale or event-ticketing spikes (`10,000+ RPS`):
* **Empirical Proof (`ticket-detail-cache-benchmark.md`):** Direct MySQL queries collapsed at **4,000 RPS** (`19.15%` success, `30s+` timeouts), whereas adding a **Redis L2 Cache** sustained **10,000–12,000 RPS** at **100% success** and **`0.52 ms – 0.62 ms` median latency** with **zero active MySQL connections**.

---

## 2. How Our Stack Solves Concurrency & Distributed Challenges

```text
                       ┌──────────────────────────────────────────┐
                       │         Client Traffic (10k+ RPS)        │
                       └────────────────────┬─────────────────────┘
                                            │
                                            ▼
                       ┌──────────────────────────────────────────┐
                       │   ddd-controller (Tomcat 200 Threads)    │
                       └────────────────────┬─────────────────────┘
                                            │
                                            ▼
┌──────────────────────────────────────────────────────────────────────────────────────┐
│                   ddd-application (TicketDetailCacheService)                         │
│                                                                                      │
│  [Tier 1: Planned L1 Local Cache] ──► Caffeine / Guava (Sub-millisecond JVM RAM)     │
│                 │ (L1 Miss)                                                          │
│                 ▼                                                                    │
│  [Tier 2: Active L2 Distributed Cache] ──► Redis 8.12.1 (Shared across all nodes)    │
│                 │ (L2 Miss)                                                          │
│                 ▼                                                                    │
│  [Concurrency Guard] ──► Redisson RLock (Only 1 thread/node queries DB on miss)      │
└─────────────────┼────────────────────────────────────────────────────────────────────┘
                  │ (Single Protected Query)
                  ▼
┌──────────────────────────────────────────┐     ┌─────────────────────────────────────┐
│   ddd-infrastructure (HikariCP + JPA)    │     │  Observability (Prometheus+Grafana) │
│   MySQL 8.0 (Source of Truth)            │     │  Real-time SLI/SLO & Bottleneck UI  │
└──────────────────────────────────────────┘     └─────────────────────────────────────┘
```

### Tool Responsibilities & Concurrency Roles

| Layer / Tool | Role in System Design | Concurrency & Distributed Problem Solved |
| :--- | :--- | :--- |
| **Spring Boot + HikariCP** | Application runtime & bounded JDBC pool (`max: 20`). | Prevents opening thousands of raw TCP connections to MySQL, failing fast rather than crashing the DB server. |
| **Redis (`RedisInfrasServiceImpl`)** | **Layer 2 (L2) Distributed Cache** (`JSON` via Jackson). | Shared memory store across horizontal Spring Boot instances; serves `10,000+ RPS` in `~0.5 ms` without touching disk or MySQL. |
| **Redisson (`RedisDistributedLockerImpl`)** | **Distributed Lock (`RLock`) & Watchdog**. | Coordinates mutual exclusion across multiple JVM nodes so concurrent threads do not overwrite stock or stampede MySQL. |
| **Prometheus + Grafana + Exporters** | **Real-Time Telemetry & Observability**. | Exposes JVM GC pauses, Tomcat thread saturation, HikariCP pool usage, and MySQL QPS to pinpoint bottlenecks scientifically. |

---

## 3. Classic Distributed Cache Failure Modes & Defenses

### 1. Cache Penetration (Xuyên thủng bộ nhớ đệm)
* **Problem:** Attackers or bugs repeatedly request non-existent IDs (e.g., `id = -1` or `999999`). Neither L1 nor Redis holds the key, so **100% of requests bypass cache and hammer MySQL**.
* **Solution:**
  1. Cache an **empty/null sentinel value** in Redis with a **short TTL (30–60 seconds)** when MySQL returns `null`.
  2. *(High-scale)* Place a **Redisson Bloom Filter (`RBloomFilter`)** in front of the cache to reject invalid IDs in $O(1)$ memory time.

### 2. Cache Stampede / Breakdown (Hiệu ứng sập bẫy / Điểm nóng hết hạn)
* **Problem:** A hot key (e.g., `PRO_TICKET:ITEM:1` during ticket launch) expires at the exact moment `10,000 RPS` hits the server. Thousands of concurrent threads miss Redis simultaneously and execute identical `SELECT` queries against MySQL.
* **Solution (Double-Checked Distributed Locking):**
  1. On Redis miss, acquire a key-specific Redisson lock (`RLock lock = redissonClient.getLock("LOCK:TICKET:" + id)`).
  2. **Re-check Redis inside the lock** (another thread may have already populated it while waiting).
  3. Only the single lock-holder queries MySQL and writes to Redis; all waiting threads immediately read from Redis upon lock release.

### 3. Cache Avalanche (Tuyết lở bộ nhớ đệm)
* **Problem:** Thousands of keys are loaded with the exact same TTL (e.g., `3600s`) and expire simultaneously, causing a massive wave of DB queries.
* **Solution:** Add a **random TTL jitter** (e.g., `3600s + Random(0, 300s)`) so keys expire gradually over time.

---

## 4. Roadmap for Next Architectural Iterations

1. **Multi-Level Caching (`L1 Caffeine/Guava + L2 Redis`):**
   * Add an in-process **L1 Cache** (`maximumSize = 10,000`, `expireAfterWrite = 10s`) inside `TicketDetailCacheService` to eliminate Redis network hops and JSON deserialization on ultra-hot keys (`15,000+ RPS`).
2. **Distributed Cache Invalidation (Redis Pub/Sub):**
   * When an admin updates a `TicketDetail`, update MySQL, delete the Redis L2 key, and publish an invalidation event via **Redis Pub/Sub** so all Spring Boot nodes evict stale L1 in-memory entries immediately.
3. **Horizontal Scaling & Load Balancing:**
   * Run multiple `ddd-start` instances (`ports 1122, 1123`) behind **Nginx / Spring Cloud Gateway** and verify distributed locking and cache consistency across nodes.
