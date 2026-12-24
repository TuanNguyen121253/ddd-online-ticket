# Cache Specification (`ddd-online-ticket`)

**Current Milestone:** `v1.0-redis-l2-cache` (Unlocked Cache-Aside Pattern)  
**Target Service:** `TicketDetailCacheService` (`ddd-application` ➔ `ddd-infrastructure`)  
**Purpose:** Define the exact key naming conventions, serialization formats, TTL rules, middleware connection limits, and concurrency constraints governing the caching layer.

---

## 1. Active Caching Pattern (`v1.0`: Unlocked Cache-Aside)

In `v1.0`, `GET /ticket/{activityId}/detail/{id}` implements a standard **Read-Through / Cache-Aside** pattern without distributed lock protection:

```text
[Client Request]
       │
       ▼
1. GET "PRO_TICKET:ITEM:{id}" (Redis L2)
       │
       ├──► [CACHE HIT] ──► Deserialize JSON -> TicketDetailDTO -> Return (200 OK)
       │
       └──► [CACHE MISS]
                 │
                 ▼
            2. SELECT * FROM ticket_detail WHERE id = ? (MySQL 8.0)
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
| **HikariCP Pool (`ddd-start`)** | **`20`** | `maximum-pool-size: 20` | Protects MySQL from opening all `151` connections, but saturates at `~2,000 RPS` on uncached reads. |
| **Tomcat Worker Threads** | **`200`** | Default embedded Tomcat pool | Queues requests if downstream DB queries stall (`> 2,000 RPS` uncached). |

---

## 4. Known `v1.0` Risks & `v2.0` Remediation Plan

Because `v1.0` uses an **unlocked Cache-Aside** flow with **no null-value caching**, three high-concurrency failure modes remain exposed:

1. **Cache Stampede (Hot-Key Breakdown):**
   * *Risk:* If `PRO_TICKET:ITEM:1` is evicted or flushed (`FLUSHDB`) while `10,000 RPS` is hitting the endpoint, hundreds of concurrent threads miss Redis simultaneously and funnel straight toward MySQL's `151` connection ceiling.
   * *`v2.0` Fix:* Guard database rebuilds with **Redisson double-checked locking (`RLock`)** via `RedisDistributedService`.
2. **Cache Penetration (Non-Existent IDs):**
   * *Risk:* `TicketDetailCacheService` currently checks `if (Objects.nonNull(ticketDetail))` before writing to Redis. Requests for non-existent IDs (e.g., `/ticket/1/detail/999999`) always return `null` from MySQL and never populate Redis—allowing repeated requests to bypass Redis completely.
   * *`v2.0` Fix:* Cache an empty sentinel marker with a short TTL (`30s–60s`) when MySQL returns `null`.
3. **Single-Node Serialization & Network Overhead:**
   * *Risk:* Every cache hit still incurs a loopback TCP round-trip to Redis (`:6319`) and Jackson `LinkedHashMap -> TicketDetail` conversion, causing Minor GC spikes (`p99` jumps) above `12,000 RPS`.
   * *`v2.0` Fix:* Add an **L1 in-memory local cache (Caffeine/Guava)** in front of Redis.
