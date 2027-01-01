# Multi-Level Cache Consistency: L1/L2 Caching, Version Fencing, and Monotonic Reads

## 1. Overview

High-read applications, such as ticket-inventory or product-catalog services, often use a multi-level caching architecture to reduce database load and read latency:

- **L1 — Local in-memory cache:** A cache inside each application instance, Guava in this project. Each server has its own independent copy.
- **L2 — Distributed cache:** A shared cache, such as Redis, accessible by all application instances.
- **Database — System of record:** The authoritative store for committed business data. Redis is a cache unless the system has explicitly designed it to be the authoritative data store.

A typical read path is:

1. Check the application instance's L1 cache.
2. On an L1 miss or when the local version is below the client version, check Redis (L2).
3. On an L2 miss, attempt a per-ticket distributed lock, check Redis again, and only if still missing load from the database and populate L2. Populate L1 with the returned value.

A typical write path updates the database and then updates or invalidates the relevant cache entries. The exact ordering matters and is discussed below.

### Key term: `stale` (outdated) cache data

**Stale means outdated, not necessarily expired.** A cache stores a copy of data so that reads are faster. When the original data changes but that copy has not yet been updated, the copy is called **stale data**. A stale entry may still have a valid TTL (time to live), so the cache can return it even though it no longer reflects the latest committed state. A cache hit therefore does not necessarily mean the data is fresh.

For example:

- L1 on Server A contains `stock=10`.
- A purchase commits, changing the stock to `8`.
- Redis is updated to `stock=8`, but Server A's L1 still contains `stock=10`.
- Server A can continue returning `10` until the entry expires, is refreshed, or is invalidated.

The challenge is that each application instance has its own L1 cache. A load balancer can route consecutive requests from the same user to different instances, which can expose different cache states.

This document compares three stages:

1. **Stage 1 — Naive L1/L2 caching without version metadata:** Stale reads can move backward when a user changes application instances.
2. **Stage 2 — Client-carried minimum-version validation:** A request tells the server the minimum version the client has already observed. This can provide **monotonic reads for that client session**, subject to important assumptions.

3. **Stage 3 — Versioned L1 invalidation:** A proposed extension to reduce cross-instance staleness.

**Implementation scope:** Stage 1 is a conceptual baseline; Stage 2 describes the supplied `TicketDetailCacheServiceRefactor` (including its behavior-preserving refactor); Stage 3 and the production safeguards in Section 5 are proposals, not verified implementations. The controller, frontend, database schema and Redis/Redisson wrappers have not been inspected.

> **Important distinction:** Redis is treated as the shared cache in the examples, not automatically as the system of record. The version-check technique is only as reliable as the source used to refresh a stale L1 entry. If Redis can return a version older than the requested minimum, the application must not silently return that older value.

---

## 2. Consistency vocabulary

| Term | Meaning in this document |
|---|---|
| **Eventual consistency** | Replicas or caches may temporarily disagree, but are expected to converge when updates or invalidations are successfully propagated and stale entries expire or are refreshed. It does not mean every read immediately returns the latest committed value. |
| **Monotonic reads** | Once a client has observed version `v`, later reads by that client do not return a version lower than `v`. |
| **Read-your-writes** | After a client successfully performs a write, its later reads observe that write or a newer state. The same minimum-version mechanism can help enforce this when the write response includes the committed version. |
| **Linearizability / strong consistency** | Each operation appears to take effect atomically at a single point in time, in an order consistent with real time. The Stage 2 mechanism does **not** provide this guarantee. |
| **Version / revision** | An ordered revision number for one resource, such as one ticket item. It allows the application to compare two snapshots of that same resource. |

### Illustrative time versions versus production revisions

The current Java service assigns `System.currentTimeMillis()` when loading a cache entry from the database. In the Stage 2 learning diagram, `v=12:00`, `v=12:05`, and `v=12:10` are shorthand for those cache-load timestamps, not database revisions. They are assumed to increase in this illustrative successful sequence only. For a production design, use monotonically increasing resource revisions such as `41`, `42`, and `43`, assigned atomically by the authoritative write path.

Do not use ordinary wall-clock timestamps as the production ordering mechanism. Clock skew, timestamp precision, and concurrent updates can make timestamps unsuitable for reliable ordering. Also, a single integer revision is **not** a version vector; a version vector is a different mechanism used to represent causal histories across distributed actors.

A database `BIGINT` revision incremented atomically with the data update is a common choice. The revision must be ordered for the same resource. Version `42` for item 1 is not necessarily comparable with version `42` for item 2.

---

## 3. Stage 1: Naive multi-level cache without version metadata

### 3.1 Cache pattern and data model

- **Pattern:** Cache-aside (lazy loading) with independent L1 caches and a shared L2 cache.
- **Data model:** `Ticket(itemId, stock)`.
- **Version metadata:** None in the cache entries or client requests.
- **Read behavior:** If an L1 key exists and has not expired, the server returns it without checking Redis or the database.

Cache-aside is a loading strategy, not a consistency guarantee by itself. With TTL expiration and successful cache refresh or invalidation, the caches may eventually converge. Before that happens, different application instances can return different values.

### 3.2 Sequence diagram — no version check

This is a conceptual baseline, not a trace of the supplied service. Redis has already been refreshed after a purchase, but Server A's L1 entry has not expired or been invalidated. The times below are illustrative and assume a still-valid L1 entry; the actual five-minute TTL is demonstrated with seconds-apart events in Stage 2.

```plantuml
@startuml
title Stage 1: Naive L1/L2 Cache Without Version Metadata

actor UserX #LightGreen
actor UserY #LightBlue

participant "Server A\n(Guava L1)" as A
participant "Server B\n(Guava L1)" as B
database "Redis\n(L2 Cache)" as DC
database "Database\n(System of Record)" as DB

== 1. 12:00 — UserX reads through Server A ==
UserX -[#green]> A : GET /tickets/1
A -[#green]> A : L1 lookup: miss
A -[#green]> DC : GET ticket:1
DC -[#green]-> A : Cache miss
A -[#green]> DB : SELECT ticket 1
DB -[#green]-> A : stock=10
A -[#green]> DC : SET ticket:1 = stock=10
A -[#green]> A : Populate L1: stock=10
A -[#green]-> UserX : stock=10

== 2. 12:05 — A purchase reduces stock to 8 ==
note over DC : Someone buys 2 tickets ->\nRedis updates to stock=8
DB -[#gray]> DB : Commit stock=8
note over DC : Refreshed to stock=8 by application (conceptual)

== 3. UserY reads through Server B ==
UserY -[#blue]> B : GET /tickets/1
B -[#blue]> B : L1 lookup: miss
B -[#blue]> DC : GET ticket:1
DC -[#blue]-> B : stock=8
B -[#blue]> B : Populate L1: stock=8
B -[#blue]-> UserY : stock=8

== 4. UserY refreshes but is routed to Server A ==
UserY -[#blue]> A : GET /tickets/1
A -[#blue]> A : L1 lookup: hit; TTL still valid
A -[#red]-> UserY : <font color=red><b>Stale response: stock=10</b></font>

note over UserY, A #MistyRose
  <font color=red><b>PROBLEM: Non-monotonic read</b></font>
  UserY previously saw stock=8, then sees stock=10.
  The observed value moved backward because Server A
  had no version metadata with which to detect the stale entry.
end note
@enduml
```

### 3.3 Problems

1. **Non-monotonic reads (user-visible time travel):** UserY sees `stock=8` on Server B and then `stock=10` on Server A. The second response is older than the first.
2. **Blind L1 cache hits:** Server A cannot tell whether its cached entry is older than the value in Redis because the entry has no comparable revision.
3. **Cross-instance disagreement:** Two users routed to different servers can see different stock values while their L1 caches are out of sync.

The issue is not that L1 caching is inherently incorrect. The issue is that this design has no mechanism to detect or repair an L1 entry that is older than a value the client has already observed.

---

## 4. Stage 2: Client-carried minimum-version validation

### 4.1 Idea

The supplied service stores a timestamp-based `version` in `TicketDetailCache`. The intended client contract is to remember the highest version observed for a ticket and send it as a **minimum acceptable version** on subsequent reads. The supplied class does not establish whether the actual client implements this contract. A production design should use a genuine resource revision instead of a cache-load timestamp.

Example data model:

```text
Ticket(itemId, stock, version)

Ticket(1, 10, 12:00)
Ticket(1,  8, 12:05)
Ticket(1,  8, 12:10)
```

In the current code these labels represent cache-load times. A cache reload at `12:10` can assign a new timestamp even if stock is still 8 and no business data changed. In the proposed production design, merely reading or refreshing a cache must never generate a new resource revision.

The request value is best understood as a **minimum version requirement**, not as the exact version the client wants. For example, if the client sends `minVersion=12:00`, a server may return version `12:05` or `12:10`.

### 4.2 Validation rule

Let:

- `localVersion` = version currently stored in this server's L1 cache.
- `minVersion` = highest version the client has already observed for this item.

The actual L1 decision rule, in the order used by the refactored method, is:

| Case | Condition | Current action |
|---|---|---|
| 1 | L1 miss | Call `getTicketDetailDistributedCache(ticketId)`. |
| 2 | L1 hit; `clientVersion == null` | Return L1. No minimum was supplied. |
| 3 | L1 hit; `clientVersion.equals(localVersion)` | Return L1. The observed version is unchanged. |
| 4 | L1 hit; `localVersion > clientVersion` | Return L1. Its version is higher than the client's. |
| 5 | L1 hit; `localVersion < clientVersion` | Reject L1 and call `getTicketDetailDistributedCache(ticketId)`. |

Cases 2–4 are equivalent to `clientVersion == null || localVersion >= clientVersion`, assuming non-null cached versions. A qualifying local timestamp does not establish that the data is globally current, or even that it represents a newer committed snapshot.

The fallback method does **not** receive `clientVersion`. It returns Redis data without validating its version; on a Redis miss it invokes the database loader. The following stronger rule is a **proposed correction**, not current behavior: validate every candidate against the minimum, consult an authoritative source if necessary, and fail explicitly rather than returning an older revision.

An ordinary opaque HTTP `ETag` is not necessarily ordered. A production minimum-version contract requires genuinely ordered revisions for the same resource.

### 4.3 Why this aims to provide monotonic reads

Suppose a client first sees version `12:05`. It stores `12:05` and sends `minVersion=12:05` on its next read.

If a later request reaches a server whose L1 cache contains version `12:00`, the server must refresh instead of returning version `12:00`. If it can obtain version `12:05` or newer, the client will not move backward.

With reliable revisions and validation of all fallback sources, this can provide **session consistency**, specifically monotonic reads. The supplied implementation checks only L1. It is not a distributed lock and it does not make every user's view globally current.

### What kind of lock is this version check?

**It is not a lock.** It is read-side minimum-version validation (also called version fencing in this document). It resembles optimistic locking because both compare versions, but they solve different problems.

| Mechanism | What it does | Example |
|---|---|---|
| Pessimistic locking | Acquires a lock before a conflicting operation can proceed. | `SELECT ... FOR UPDATE` during a purchase. |
| Optimistic locking | Checks the expected revision when writing; rejects a conflicting update. | `UPDATE ... WHERE version = :expectedVersion`. |
| Minimum-version validation | Rejects a read snapshot older than the client's observed revision; refreshes or fails the read. | `localVersion < minVersion`. |

The read check does not reserve a ticket, prevent another transaction from writing, or acquire a distributed lock. A cache refresh can still wait for network I/O, and underlying cache/database operations may use internal synchronization. Thus, no distributed read lock is required, but zero blocking is not guaranteed.

### 4.4 Sequence diagrams — actual service flow

#### 4.4.1 Complete read path and all five L1 cases

The diagram follows the supplied service and the behavior-preserving refactor. The lock participant represents `RedisDistributedLocker`; the domain service is the entry point to database access. Client requests and responses are conceptual because the controller and frontend were not supplied.

```plantuml
@startuml
title Current implementation: L1 version check and cache-aside fallback
actor Client
participant "TicketDetailCacheServiceRefactor" as S
participant "Guava L1" as L1
database "Redis L2" as L2
participant "RedisDistributedLocker" as Lock
participant "TicketDetailDomainService" as Domain
database "Database" as DB

Client -> S : getTicketDetailById(ticketId, clientVersion)
alt ticketId == null
    S --> Client : null
else valid ticketId
    S -> L1 : getIfPresent(ticketId)
    L1 --> S : localCache or null
    alt Case 1: L1 miss
        S -> S : getTicketDetailDistributedCache(ticketId)
    else Case 2: clientVersion == null
        S --> Client : localCache (no minimum supplied)
    else Case 3: clientVersion == localVersion
        S --> Client : localCache (same version)
    else Case 4: clientVersion < localVersion
        S --> Client : localCache (higher local version)
    else Case 5: clientVersion > localVersion
        S -> S : getTicketDetailDistributedCache(ticketId)
    end
    opt Case 1 or Case 5: L2 fallback
        S -> L2 : getObject(PRO_TICKET:ITEM:<ticketId>)
        L2 --> S : cached value or null
        alt L2 hit
            note over S,L2 : No minimum-version check
        else L2 miss
            S -> S : getTicketDetailDatabase(ticketId)
            S -> Lock : tryLock(1, 5, SECONDS)
            Lock --> S : acquired?
            alt acquired
                S -> L2 : getObject(key) again
                L2 --> S : cached value or null
                alt Second L2 lookup misses
                    S -> Domain : getTicketDetailById(ticketId)
                    Domain -> DB : Load ticket (conceptual)
                    DB --> Domain : TicketDetail
                    Domain --> S : TicketDetail
                    S -> S : Build TicketDetailCache with\nSystem.currentTimeMillis()
                    S -> L2 : setObject(key, cache)
                else Second L2 lookup hits
                    note over S : Reuse Redis value; skip database
                end
            else lock not acquired
                note over S : Database loader attempts to return null
            end
            S -> Lock : unlock() in finally
            note over S,Lock #MistyRose
              Current code calls unlock even if acquisition failed.
              Ownership and lease expiry handling need verification.
            end note
        end
        alt Non-null result and no exception
            S -> L1 : put(ticketId, cache)
            note over S,L1 : Unconditional put; no version fencing
            S --> Client : cache
        else Null result after lock failure
            S -> L1 : put(ticketId, null)
            note over S,L1 #MistyRose : Guava rejects null values
        end
    end
end
@enduml
```

Exceptions are omitted from the normal branches for readability: the database loader wraps caught exceptions in `RuntimeException`, and its `finally` block can itself throw depending on the lock wrapper. A thrown exception stops the normal fallback flow.

#### 4.4.2 Cross-instance session example — successful path

To reflect the actual invalidation code, purchases are shown as assumed external database commits followed by `orderTicketByUser()` on Server B. The supplied method itself does not purchase tickets or update the database. Redis is deleted, not directly updated by the database; it is repopulated by a later read. All steps occur within the validity of Server A's original five-minute L1 entry. Times are illustrative cache-load timestamps (seconds apart), not committed revisions.

```plantuml
@startuml
title Stage 2: Client version check across two Guava L1 instances
actor UserX #LightGreen
actor UserY #LightBlue
participant "Server A\n(Guava L1)" as A
participant "Server B\n(Guava L1)" as B
database "Redis L2" as DC
participant "Distributed lock" as Lock
database "Database" as DB

== 1. Initial read at 12:00:00 ==
UserX -> A : getTicketDetailById(1, null)
A -> A : Case 1: L1 miss
A -> DC : getObject(key)
DC --> A : miss
A -> Lock : tryLock(1, 5, SECONDS)
Lock --> A : true
A -> DC : double-check Redis
DC --> A : miss
A -> DB : Read via domain service
DB --> A : stock=10
A -> A : Create cache with timestamp v1
A -> DC : setObject(stock=10, v1)
A -> Lock : unlock()
A -> A : L1.put(stock=10, v1)
A --> UserX : stock=10, v1
UserX -> UserX : Remember v1 (assumed client behavior)

== 2. First read on warm L1 ==
UserY -> A : getTicketDetailById(1, null)
A -> A : Case 2: clientVersion is null
A --> UserY : stock=10, v1
UserY -> UserY : Remember v1
UserX -> A : getTicketDetailById(1, v1)
A -> A : Case 3: equal versions
A --> UserX : stock=10, v1

== 3. Purchase commits externally; invalidate on B ==
DB -> DB : Assumed committed stock=8
B -> B : orderTicketByUser(1): invalidate local L1
B -> DC : delete(key)
note over A : A still holds stock=10, v1

== 4. UserY reads through B at 12:00:30 ==
UserY -> B : getTicketDetailById(1, v1)
B -> B : Case 1: L1 miss
B -> DC : getObject(key)
DC --> B : miss
B -> Lock : tryLock(1, 5, SECONDS)
Lock --> B : true
B -> DC : double-check Redis
DC --> B : miss
B -> DB : Read via domain service
DB --> B : stock=8
B -> B : Create cache with timestamp v2 > v1
B -> DC : setObject(stock=8, v2)
B -> Lock : unlock()
B -> B : L1.put(stock=8, v2)
B --> UserY : stock=8, v2
UserY -> UserY : Remember v2

== 5. UserY returns to A ==
UserY -> A : getTicketDetailById(1, v2)
A -> A : Case 5: local v1 < client v2
A -> DC : getObject(key)
DC --> A : stock=8, v2
A -> A : L1.put(stock=8, v2)
A --> UserY : stock=8, v2
note over A,DC : Successful example only; L2 is not validated.

== 6. UserX returns to A ==
UserX -> A : getTicketDetailById(1, v1)
A -> A : Case 4: local v2 > client v1
A --> UserX : stock=8, v2
UserX -> UserX : Remember v2
@enduml
```

#### 4.4.3 Failure scenario — Redis returns a lower version

```plantuml
@startuml
title Current limitation: minimum version lost on fallback
actor Client
participant "Service / Guava L1" as S
database "Redis L2" as R
Client -> S : getTicketDetailById(1, 43)
S -> S : localVersion=41; reject L1
S -> R : getObject(key) (no minVersion)
R --> S : version=42
S -> S : L1.put(version=42)
S --> Client : version=42
note over Client,S #MistyRose
  Client required 43 but received 42.
  Monotonic reads are not guaranteed.
end note
@enduml
```

### 4.5 What Stage 2 attempts to solve

1. **Rejects an L1 value below the client version:** After UserY has observed version `12:05`, a later request carrying `minVersion=12:05` cannot be served from an L1 entry at version `12:00`.
2. **Avoids an unnecessary Redis call when L1 is sufficiently new:** If L1 contains version `12:10` and the client sends `minVersion=12:05`, the server can return version `12:10` directly.
3. **Does not lock ordinary L1 hits or L2 hits:** The version check itself is not a lock. The current service does acquire a distributed lock on an L2 miss for cache population.

### 4.6 What Stage 2 does not solve

1. **No global freshness guarantee:** A client with `minVersion=12:00` may still receive version `12:00` even when Redis already has version `12:05`. The response is monotonic relative to what that client has previously observed, but it is not necessarily the latest committed state.
2. **No automatic cross-user convergence:** Different users can still see different versions on different servers until caches refresh or invalidation events are processed.
3. **No guarantee if L2 is behind the required version:** If Redis is a lagging replica or has not yet been updated, it may return a version lower than `minVersion`. The application must retry against a source that can satisfy the minimum or fail the read explicitly.
4. **No protection against a faulty version/write path:** The version must be incremented atomically with the corresponding data update. If stock changes without the revision changing, the check cannot detect the change.
5. **No protection against out-of-order HTTP responses at the UI:** Two concurrent requests can be processed in order but arrive at the browser in the opposite order. The client should apply a response only when its version is at least the latest version already rendered for that item.

---

## 5. Proposed production safeguards and common pitfalls

The safeguards below are proposed improvements; they are not present in the supplied service unless explicitly stated.

### 5.1 Generate a reliable per-item revision

Replace `System.currentTimeMillis()` at cache creation with a revision carried by the committed ticket data. Increment the revision in the same atomic database operation or transaction that changes the business data.

For example, an optimistic-locking update may look like this:

```sql
UPDATE ticket_inventory
SET stock = :new_stock,
    version = version + 1
WHERE item_id = :item_id
  AND version = :expected_version;
```

The application must check the affected-row count. If it is zero, another transaction may have updated the row first; the application must reload and retry or report a concurrency conflict.

This is where **optimistic locking** applies: it protects concurrent writes. The read-side comparison `localVersion >= minVersion` is a separate **version-fencing / minimum-version validation** technique. It does not, by itself, implement optimistic locking.

### 5.2 Never allow an L1 cache entry to regress

A subtle race can still break the design:

1. Request A reads version `42` from Redis but is delayed before updating L1.
2. Request B reads and stores version `43` in L1.
3. Request A resumes and blindly overwrites L1 with version `42`.

The cache update must therefore be atomic and monotonic: replace the current entry only when the incoming revision is newer.

Conceptually:

```java
ticketDetailLocalCache.asMap().compute(ticketId, (key, current) -> {
    if (current == null || incoming.getVersion() > current.getVersion()) {
        return incoming;
    }
    return current;
});
```

The exact implementation depends on the cache library and object model. The key property is that a delayed older read must not overwrite a newer cached value.

The same rule should be considered for Redis writes when multiple writers can publish updates out of order. Store the data and revision together, and use an atomic operation (for example, a transaction or Lua script) to prevent an older write from replacing a newer revision.

### 5.3 Handle a refresh source that is behind the requested version

The current `getTicketDetailDistributedCache(ticketId)` drops the client version. A proposed change is to pass `minVersion` into this method and validate the selected Redis/database result before returning it. Do not assume that Redis always has the latest committed revision. Redis may be updated asynchronously, may be a replica, or may be temporarily inconsistent with the database write path.

When a request carries `minVersion=42` and Redis returns version `41`, possible policies include:

- Read from the database primary or another source guaranteed to have committed version `42` or newer.
- Retry Redis for a bounded period while waiting for cache propagation.
- Return a retryable response, such as HTTP `503 Service Unavailable`, with an appropriate retry policy.

The correct choice depends on latency and availability requirements. What must not happen is silently returning version `41` as though it satisfied `minVersion=42`.

### 5.4 Propagate the client's highest observed version

A simple API contract could use:

```http
GET /tickets/1
X-Min-Resource-Version: 42
```

and return:

```http
HTTP/1.1 200 OK
X-Resource-Version: 43
Content-Type: application/json

{
  "itemId": 1,
  "stock": 7,
  "version": 43
}
```

The client stores the maximum version observed for that resource and sends it on subsequent reads. The token should be scoped to the resource (and, where appropriate, the user's session or workflow).

The client should also avoid rendering an older response that arrives late:

```javascript
if (response.version >= lastRenderedVersion[itemId]) {
  render(response);
  lastRenderedVersion[itemId] = response.version;
}
```

This client-side response-order check complements server-side minimum-version validation; it does not replace it.

### 5.5 Keep the guarantee's scope clear

The technique provides a per-client, per-resource minimum-version guarantee only when:

- The client carries forward the highest version it has observed.
- Versions are reliably ordered for the same resource.
- The version and resource data describe the same committed snapshot.
- The L1 cache never regresses to an older revision.
- A refresh source can provide the requested minimum, or the server refuses to return a lower revision.

It does not automatically coordinate versions across unrelated resources, browser tabs, devices, or independent sessions. Those scopes need an explicit token-sharing policy if they are part of the requirement.

---

### 5.6 Current lock and invalidation caveats

- `tryLock(1, 5, TimeUnit.SECONDS)` is assumed to mean up to one second of waiting and a five-second lease, subject to the custom wrapper. A lease can expire while loading data.
- The unconditional `unlock()` in `finally` can attempt to unlock a lock that was not acquired or is no longer owned. Verify the wrapper and release only a lock still owned by the current thread.
- Returning `null` on lock timeout can lead to a Guava `put(ticketId, null)` failure. Define an explicit bounded retry or failure policy instead.
- `orderTicketByUser()` invalidates only the current JVM's L1 and deletes the Redis key. It contains no database update, transaction boundary, or event publication. An external write should commit before invalidation, with additional protection against stale in-flight fills.
- Guava `initialCapacity(10)` and `concurrencyLevel(12)` are configuration hints, not limits on entries or concurrent callers. The supplied cache uses a five-minute write expiry and does not specify a maximum size.

## 6. Stage 3: Reduce cross-user staleness with L1 invalidation (proposed)

A corrected Stage 2 can prevent a particular client from receiving a revision older than the one it has already seen. The current implementation only rejects older L1 timestamps. It does not proactively refresh every server's L1 cache when a write occurs.

A common next step is to publish a cache-invalidation event after a successful write:

1. Update the database and commit the new revision.
2. Update or invalidate the Redis entry according to the write strategy.
3. Publish an event such as `{ itemId: 1, version: 42 }`.
4. Each application instance receives the event and evicts or refreshes its L1 entry for that item.

This reduces the time during which different application instances hold different values. It is still generally **eventual**, not instantaneous global consistency.

### 6.1 Redis Pub/Sub vs. Kafka

| Option | Characteristics | Main limitation |
|---|---|---|
| **Redis Pub/Sub** | Simple, low-latency broadcast for cache invalidation. | Messages are not retained for disconnected subscribers. A server that misses a message may keep stale L1 data until another refresh or expiry. |
| **Kafka** | Durable event log; consumers can resume and replay events. Useful when invalidation must be recoverable and observable. | Consumer lag means invalidation is not instantaneous. It also introduces more operational complexity. |

### 6.2 Protect against invalidation/refill races

An invalidation event alone is not enough if an old in-flight cache load can repopulate an entry after the invalidation has been processed.

For stronger protection, keep a per-item version watermark (the newest revision known to the instance). When an event for version `42` arrives:

- Advance the local watermark to at least `42`.
- Evict the cached value if its version is below `42`.
- Reject an in-flight or later cache fill whose version is below the watermark.

This combines event-driven invalidation with the same version-fencing idea used in Stage 2. Event delivery, watermark updates, and cache fills must be implemented carefully and atomically enough for the required guarantee.

---

## 7. Ticket-inventory warning: cache consistency is not oversell protection

A cached stock count is useful for displaying approximate availability, but it must not be treated as the final authority for selling or reserving tickets.

Two users can read the same cached value and attempt to buy the last ticket at the same time. Monotonic reads do not serialize those purchases and do not prevent overselling.

The experimental [Level 1 endpoint](../../01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code) updates MySQL without evicting Redis or Guava entries or advancing the version exposed in cached responses. Detail reads can therefore serve older stock after a successful deduction.

A purchase or reservation needs an atomic write-side rule. For example:

```sql
UPDATE ticket_inventory
SET stock = stock - :quantity,
    version = version + 1
WHERE item_id = :item_id
  AND stock >= :quantity;
```

Run this as a database transaction and check the affected-row count:

- **1 row updated:** the reservation succeeded.
- **0 rows updated:** there was insufficient stock or the item was not available; reject or retry according to the business flow.

For systems using a separate reservation service or Redis-based inventory, the reservation mechanism must likewise be atomic and must have a durable reconciliation strategy. Cache versioning improves read behavior; it is not a substitute for correct inventory-write concurrency control.

---

## 8. Summary comparison

| Dimension | Stage 1: No version metadata | Stage 2: Client minimum-version validation | Stage 3: Versioned L1 invalidation |
|---|---|---|---|
| **L1/L2 architecture** | Independent L1 caches + shared L2 | Same | Same, with invalidation events |
| **Version metadata** | None | Cache-load timestamp in current code; resource revision proposed | Per-resource revision in data/events/watermark (proposed) |
| **Same client switches servers** | May receive an older value | Rejects older L1; L2 may still return an older version. Full guarantee requires proposed safeguards | Monotonic reads if combined with corrected Stage 2 |
| **Server ahead of client** | No explicit comparison | Can serve L1 when `localVersion >= minVersion` | Same |
| **Different users see the same revision immediately** | No | No | Not guaranteed; convergence is faster but event delivery is asynchronous |
| **Protects concurrent purchases from overselling** | No | No | No; requires atomic write-side inventory control |
| **Main trade-off** | Simple, but stale L1 reads are invisible | Better per-client read monotonicity; extra token and fallback logic | Better cross-instance freshness; event infrastructure and race handling required |

### Practical progression

1. **Start with cache-aside and TTLs** when temporary staleness is acceptable.
2. **Add per-resource revisions and client-carried minimum versions** when users must not see data move backward as requests move between application instances.
3. **Add versioned invalidation events** when cross-instance stale windows need to be shorter.
4. **Use atomic database or reservation operations** for correctness-critical actions such as purchasing the last ticket.

> **Final takeaway:** `localVersion >= minVersion` is a useful way to provide monotonic reads for a client session. It is not a guarantee that every user always sees the latest value, and it is not strong consistency. Its correctness depends on ordered per-resource revisions, validation of all refresh sources, monotonic cache updates, and correct handling of concurrent responses. The current service demonstrates the L1 decision rule but does not yet implement all these safeguards.