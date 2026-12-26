# Cache Specification (`ddd-online-ticket`)

**Current state:** two flows exist: unlocked cache-aside (section 1) and cache-aside with a Redisson lock ([request flows](../../01-software-design/ARCHITECTURE.md#3-request-flows))  
**Target Service:** `TicketDetailCacheService` (`ddd-application` ➔ `ddd-infrastructure`)  
**Purpose:** Define the exact key naming conventions, serialization formats, TTL rules, middleware connection limits, and concurrency constraints governing the caching layer.

---

## 1. Active Caching Pattern (`v1.0`: Unlocked Cache-Aside)

`GET /ticket/l2-cache/{ticketId}/detail/{detailId}` implements a standard **Cache-Aside** pattern without distributed lock protection:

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
                 └──► [Null]  ──► Do NOT cache (Known v1.0 Penetration Risk)
```

![Redis L2 Cache-Aside Pattern](./images/v1.0.0-redis-cache-aside-pattern.png)
---

## 2. Key Naming & Data Schema Specification

| Attribute | Specification | Example / Details |
| :--- | :--- | :--- |
| **Key Prefix** | `PRO_TICKET:ITEM:` | Namespaced by domain (`PRO_TICKET`) and entity (`ITEM`) |
| **Full Key Format** | `PRO_TICKET:ITEM:{itemId}` | `PRO_TICKET:ITEM:1` |
| **Data Structure** | Redis `STRING` (JSON payload) | Stored via `RedisTemplate<Object, Object>` |
| **Key Serializer** | `StringRedisSerializer` | Human-readable UTF-8 keys in `redis-cli` |
| **Value Serializer** | `Jackson2JsonRedisSerializer` + `JavaTimeModule` | Serializes `LocalDateTime` (`saleStartTime`) as ISO-8601 strings instead of timestamps |
| **Expiration (`TTL`)** | `-1` (No expiration in `v1.0`) | Planned `v2.0`: `3600s` + random jitter (`0–300s`) to prevent Cache Avalanche |

---

## 3. Infrastructure Connection Limits & Capacity Ceilings

Understanding the mismatch between Redis and MySQL connection ceilings explains why cache misses under high concurrency threaten database stability:

| Layer / Component | Max Connections | Current `v1.0` Configuration | Architectural Impact |
| :--- | :--- | :--- | :--- |
| **Redis 8.12.1 (`maxclients`)** | **`10,000`** | Default standalone limit (`:6319`) | Easily absorbs `10,000+ RPS` read bursts (`0.52ms–0.62ms` `p50`). |
| **MySQL 8.0 (`max_connections`)** | **`151`** | Default server limit (`:3306`) | **66x smaller than Redis (`151` vs `10,000`)**. Cannot absorb raw cache-miss storms. |
| **HikariCP Pool (`ddd-start`)** | **`100`** | `maximum-pool-size: 100` | Stays below MySQL's `151` connections. The `~2,000 RPS` uncached limit was measured in the v1.0.0 benchmark. |
| **Tomcat Worker Threads** | **`200`** | `server.tomcat.threads.max: 200` | Queues requests if downstream DB queries stall (`> 2,000 RPS` uncached). |

---

## 4. Known `v1.0` Risks & `v2.0` Remediation Plan

Risk 1 is fixed on the distributed-lock endpoint only. Risks 2 and 3 remain on both cached endpoints:

1. **Cache Stampede (Hot-Key Breakdown):**
   * *Risk:* If `PRO_TICKET:ITEM:1` is evicted or flushed (`FLUSHDB`) while `10,000 RPS` is hitting the endpoint, hundreds of concurrent threads miss Redis simultaneously and funnel straight toward MySQL's `151` connection ceiling.
   * *Fix (implemented on `/ticket/distributed-lock-l2-cache/...`):* Guard database rebuilds with **Redisson double-checked locking (`RLock`)** via `RedisDistributedService`. `/ticket/l2-cache/...` is still exposed.
2. **Cache Penetration (Non-Existent IDs):**
   * *Risk:* `TicketDetailCacheService` currently checks `if (detail != null)` before writing to Redis. Requests for non-existent IDs (e.g., `/ticket/l2-cache/1/detail/999999`) always return `null` from MySQL and never populate Redis—allowing repeated requests to bypass Redis completely.
   * *`v2.0` Fix:* Cache an empty sentinel marker with a short TTL (`30s–60s`) when MySQL returns `null`.
3. **Single-Node Serialization & Network Overhead:**
   * *Risk:* Every cache hit still incurs a loopback TCP round-trip to Redis (`:6319`) and Jackson `LinkedHashMap -> TicketDetail` conversion, causing Minor GC spikes (`p99` jumps) above `12,000 RPS`.
   * *`v2.0` Fix:* Add an **L1 in-memory local cache (Guava)** in front of Redis.
