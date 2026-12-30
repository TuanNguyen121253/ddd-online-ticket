# Cache Specification (`ddd-online-ticket`)

**Current state:** three cached flows exist: unlocked L2 cache-aside (`v1.0`, section 1), L2 cache-aside with a Redisson distributed lock (`v1.1`, [request flows](../../01-software-design/ARCHITECTURE.md#3-request-flows)), and L1 Guava local cache in front of the locked L2 flow (`v1.2`, section 2)  
**Target Service:** `TicketDetailCacheService` (`ddd-application` ➔ `ddd-infrastructure`)  
**Purpose:** Define the exact key naming conventions, serialization formats, TTL rules, middleware connection limits, and concurrency constraints governing the multi-level caching layer.

---

## 1. Active Caching Patterns

### 1.1 `v1.0`: Unlocked L2 Cache-Aside (`GET /ticket/l2-cache/{ticketId}/detail/{detailId}`)

Implements a standard **Cache-Aside** pattern against Redis L2 without distributed lock protection:

```text
[Client Request]
       │
       ▼
1. GET "PRO_TICKET:ITEM:{id}" (Redis L2)
       │
       ├──► [CACHE HIT] ──► Deserialize JSON -> TicketDetail -> TicketDetailDTO -> Return (200 OK)
       │
       └──► [CACHE MISS]
                 │
                 ▼
            2. SELECT * FROM ticket_item WHERE id = ? (MySQL 8.0)
                 │
                 ├──► [Found] ──► SET "PRO_TICKET:ITEM:{id}" in Redis -> Return
                 └──► [Null]  ──► Do NOT cache (Known Penetration Risk)
```

![Redis L2 Cache-Aside Pattern](./images/v1.0.0-redis-cache-aside-pattern.png)

---

### 1.2 `v1.2`: Multi-Level L1 Guava + L2 Redis + Distributed Lock (`GET /ticket/l1-l2-cache/{ticketId}/detail/{detailId}`)

Places an in-process **Guava L1 cache** in front of the Redisson-locked Redis L2 cache-aside flow to absorb high-RPS traffic (`30,000+ req/s` across North/Central/South regions) in JVM memory without Redis TCP round-trips or JSON deserialization:

```text
[Client Request]
       │
       ▼
1. Get local cache: ticketDetailLocalCache.getIfPresent(id) (Guava L1)
       │
       ├──► [L1 CACHE HIT] ──► Return TicketDetail immediately (zero network/lock overhead)
       │
       └──► [2.1 No, L1 CACHE MISS] ──► Get L2 cache: GET "PRO_TICKET:ITEM:{id}" (Redis L2)
                 │
                 ├──► [L2 CACHE HIT] ──► 2.2 Set local (Guava L1) ──► Return cache data
                 │
                 └──► [L2 CACHE MISS] ──► Acquire Redisson RLock ("PRO_LOCK_KEY_ITEM{id}", wait 1s, lease 5s)
                           │
                           ├──► [Lock Timeout & Redis still empty] ──► Throw TicketBusyException (HTTP 503)
                           ├──► [Double-Check Redis Hit inside lock] ──► Set local (Guava L1) ──► Return
                           └──► [Still Miss] ──► Read MySQL DB
                                                   ├──► 3.1 Return row (if non-null)
                                                   ├──► 3.2 SET key in Redis L2
                                                   └──► 3.3 Set local in Guava L1 ──► Return
```

![Multi-Level L1 Guava + L2 Redis + Distributed Lock Architecture](./images/v1.2.0-l1-l2-cache-pattern.png)

---

## 2. Key Naming & Data Schema Specification

### 2.1 L1 In-Memory Cache (`Guava Cache<Long, TicketDetail>`)

| Attribute | Specification | Details / Constraints |
| :--- | :--- | :--- |
| **Implementation** | `com.google.common.cache.Cache<Long, TicketDetail>` | Instantiated in `TicketDetailCacheService` (`ddd-application`) |
| **Key Type** | `Long` (`detailId`) | Direct JVM heap reference (`1`, `2`, ...) |
| **Value Type** | `TicketDetail` (Java object reference) | **Shared across request threads — must NEVER be mutated in place** |
| **Capacity** | `initialCapacity(10)`, `maximumSize(1000)` | LRU/segmented eviction once `1,000` entries are exceeded |
| **Concurrency Level** | `concurrencyLevel(12)` | Matches 12-CPU host concurrency for concurrent segment writes |
| **Expiration (`TTL`)** | `expireAfterWrite(10, TimeUnit.MINUTES)` | Per-instance write TTL; no cross-instance Redis Pub/Sub invalidation yet |
| **Observability** | `recordStats()` | Registered with `TicketCacheMetrics` (`[Cache]` telemetry in `app.log`) |

### 2.2 L2 Distributed Cache (`Redis 8.12.1`) & Distributed Lock (`Redisson`)

| Attribute | Specification | Example / Details |
| :--- | :--- | :--- |
| **L2 Cache Key Prefix** | `PRO_TICKET:ITEM:` | Namespaced by domain (`PRO_TICKET`) and entity (`ITEM`) |
| **L2 Full Key Format** | `PRO_TICKET:ITEM:{itemId}` | `PRO_TICKET:ITEM:1` |
| **L2 Data Structure** | Redis `STRING` (JSON payload) | Stored via `RedisTemplate<Object, Object>` |
| **L2 Key Serializer** | `StringRedisSerializer` | Human-readable UTF-8 keys in `redis-cli` |
| **L2 Value Serializer** | `Jackson2JsonRedisSerializer` + `JavaTimeModule` | Serializes `LocalDateTime` (`saleStartTime`) as ISO-8601 strings instead of timestamps |
| **L2 Expiration (`TTL`)** | `-1` (No expiration yet) | Planned: `3600s` + random jitter (`0–300s`) to prevent Cache Avalanche |
| **Distributed Lock Key** | `PRO_LOCK_KEY_ITEM{itemId}` | `PRO_LOCK_KEY_ITEM1` (`tryLock(1, 5, TimeUnit.SECONDS)` via `RedisDistributedService`) |

---

## 3. Infrastructure Connection Limits & Capacity Ceilings

Understanding the capacity progression from MySQL ➔ Redis L2 ➔ Guava L1 explains how each layer protects downstream resources:

| Layer / Component | Max Connections / Capacity | Current Configuration | Architectural Impact |
| :--- | :--- | :--- | :--- |
| **Guava L1 Cache (`ddd-application`)** | **`1,000` entries** *(in-memory)* | `maximumSize(1000)`, `expireAfterWrite(10m)` | Eliminates network I/O and JSON deserialization on hot keys (`0` Redis commands/sec on L1 hits). |
| **Redis 8.12.1 (`maxclients`)** | **`10,000` connections** | Default standalone limit (`:6319`) | Easily absorbs `10,000+ RPS` L2 read bursts (`0.52ms–0.62ms` `p50`) and L1 expiry fallbacks. |
| **MySQL 8.0 (`max_connections`)** | **`151` connections** | Default server limit (`:3306`) | **66x smaller than Redis (`151` vs `10,000`)**. Protected from cache-miss storms by Redisson `RLock`. |
| **HikariCP Pool (`ddd-start`)** | **`100` connections** | `maximum-pool-size: 100` | Stays below MySQL's `151` connections. The `~2,000 RPS` uncached limit was measured in the v1.0.0 benchmark. |
| **Tomcat Worker Threads** | **`200` threads** | `server.tomcat.threads.max: 200` | Queues requests if downstream DB queries stall (`> 2,000 RPS` uncached). |

---

## 4. Known Risks & Remediation Status

| # | Risk | Status | Details & Next Steps |
| :--- | :--- | :--- | :--- |
| **1** | **Cache Stampede (Hot-Key Breakdown)** | **Mitigated** on `/distributed-lock-l2-cache` & `/l1-l2-cache` | Guarded by Redisson double-checked locking (`PRO_LOCK_KEY_ITEM{id}`, `wait=1s`, `lease=5s`), returning HTTP `503` (`TicketBusyException`) on timeout. `/ticket/l2-cache/...` remains intentionally unlocked as a baseline. |
| **2** | **Single-Node Redis Serialization & Network Overhead** | **Mitigated** on `/l1-l2-cache` | Adding **Guava L1 (`v1.2`)** eliminates loopback TCP round-trips to Redis (`:6319`) and Jackson deserialization GC pressure on hot ticket reads. |
| **3** | **L1 Stale Data Across Instances** | **Open (`v1.2` Trade-off)** | Guava L1 entries stay cached per JVM for up to `10 minutes` (`expireAfterWrite`). **Never decide a ticket sale or stock deduction from L1 cache.** The [Level 1 stock update](../../01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code) leaves Redis and Guava untouched. Post-commit invalidation remains planned. |
| **4** | **Cache Penetration (Non-Existent IDs)** | **Open (`Planned`)** | `TicketDetailCacheService` checks `if (detail != null)` before writing to Redis or Guava (Guava rejects `null` values). Requests for non-existent IDs (e.g., `/detail/999999`) still hit MySQL. Planned fix: cache a short-TTL (`30s–60s`) empty sentinel marker or Redisson Bloom Filter. |
