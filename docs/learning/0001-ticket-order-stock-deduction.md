# 0001 · Ticket order stock deduction

The four `GET /orders/learning/{ticketId}/{quantity}/...` routes are experiments in deducting stock from a ticket item. Each successful request changes inventory. The handlers return a boolean and create no order or reservation.

| Route suffix | What it demonstrates | Failure to watch for |
| --- | --- | --- |
| `database-non-idempotence` | MySQL subtracts from the current stock if enough remains. | A repeated request can deduct again. Concurrent writes to the same item contend for its row lock. |
| `database-compareandswap` | MySQL subtracts only if stock still equals the value the application read. | A concurrent update can make the read stale. The request returns `false` even when there is stock left. |
| `cache-non-idempotence` | The app reads and writes the Redis stock counter in separate commands, then deducts in MySQL. | Concurrent requests can overwrite each other's Redis updates. |
| `lua-non-idempotence` | A Lua script checks and deducts stock atomically in Redis, then the app deducts in MySQL. | A failed MySQL update can leave an extra deduction in Redis. |

## 1. MySQL relative decrement

`GET /orders/learning/1/1/database-non-idempotence`

The application reads MySQL first. If the read shows enough stock, the update subtracts from the **current** value using `SET stock_available = stock_available - :quantity` and `WHERE id = :ticketId AND stock_available >= :quantity`.

If two requests both read `1000`, their updates can both succeed. MySQL serializes the writes to that row. The first write changes `1000 → 999`, and the second changes `999 → 998`. With one ticket left, only the first update can deduct it. The pre-read adds a round trip and can become stale while the requests wait to update the row.

### Duplicate deductions on retries

A client can retry after MySQL commits but the response is lost. A double-click can also submit the same purchase twice. Since the endpoint has no purchase identifier, each request can deduct stock while enough remains. One intended purchase can consume two units, so the item can appear sold out early. The MySQL stock predicate prevents the counter from going below zero for positive quantities.

## 2. MySQL compare-and-swap

`GET /orders/learning/1/1/database-compareandswap`

After reading the stock, the application sends it as `oldStockAvailable`. The update sets stock to `oldStockAvailable - quantity` only where the row still has that exact stock. The service makes one attempt per request.

```mermaid
sequenceDiagram
    participant A as Request A
    participant B as Request B
    participant DB as MySQL
    A->>DB: Read stock
    DB-->>A: 1000
    B->>DB: Read stock
    DB-->>B: 1000
    A->>DB: Set stock to 999 if stock equals 1000
    DB-->>A: 1 row updated, returns true
    B->>DB: Set stock to 999 if stock equals 1000
    DB-->>B: 0 rows updated, returns false
```

The race is between the read and the update. The conditional write detects it and rejects B's stale update. A later identical request can read `999` and deduct to `998`, so CAS still allows repeated deductions at the API level.

### CAS conflicts can leave stock unsold

The service returns `false` after a CAS mismatch without rereading and retrying. In the example above, one deduction fails even though `999` tickets remain. Under load, these conflicts can reduce the number of successful deductions while stock is still available.

## 3. Use Redis GET and SET followed by MySQL

`GET /orders/learning/3/1/cache-non-idempotence`

The app reads `TICKET:3:STOCK`, checks the quantity in Java, and writes the new value back with a separate Redis command. When the cache step succeeds, the app runs the same guarded MySQL decrement as in section 1.

```mermaid
sequenceDiagram
    participant A as Request A
    participant B as Request B
    participant R as Redis
    participant DB as MySQL
    Note over R,DB: Both start at 1000
    A->>R: GET stock
    R-->>A: 1000
    B->>R: GET stock
    R-->>B: 1000
    A->>R: SET stock to 999
    B->>R: SET stock to 999
    A->>DB: Deduct 1 if enough remains
    B->>DB: Deduct 1 if enough remains
    Note over R,DB: Redis ends at 999, MySQL ends at 998
```

Both requests can return `true`. Redis loses one deduction because both requests write the same result from the same starting value. MySQL still checks stock when it applies each write.

### Lost cache updates and duplicate purchases

The Redis read-modify-write race can affect two distinct purchases, as the diagram shows. Replaying the same purchase introduces a separate problem because MySQL can apply another deduction.

## 4. Redis Lua followed by MySQL

`GET /orders/learning/3/1/lua-non-idempotence`

Lua puts the Redis read, stock check, and write inside one atomic script. Two accepted scripts against the same key apply in sequence, so Redis records both deductions. The MySQL update runs afterward as a separate operation. The app has no step to restore the Redis counter if the database update fails.

```mermaid
flowchart LR
    A["Redis and MySQL both start at 1000"] --> B["Lua deducts 1 in Redis"]
    B --> C{"MySQL deduction succeeds?"}
    C -->|Yes| D["Redis 999, MySQL 999. Return true."]
    C -->|Fails before commit| E["Redis 999, MySQL 1000. Return false."]
```

The failure branch also applies to the separate GET and SET route. Mixing cache-backed and database-only routes for the same item can also make the counters diverge because database-only deductions skip Redis.

### Duplicate purchases can still deduct twice

Two submissions of the same purchase can each complete the Lua script and the MySQL update. Redis executes the scripts independently because neither submission carries a purchase identifier.

## What the JMeter comparison showed

The direct guarded decrement reached 200 deductions. Direct CAS lost attempts to stale reads. In the reported cache-backed CAS variants, Lua serialized the Redis deductions, but MySQL could receive them out of order. A rejected transition could then leave later requests with expected stock values below the MySQL stock. The [JMeter result matrix](../05-performance-testing/benchmarks/jmeter-stock-deduction-results.md) records the counts and walks through that sequence.

## Possible solutions

**Deduplicate purchase attempts.** Assign each intended purchase an idempotency key, and reuse it on retries. Enforce uniqueness for the key in MySQL, and record the outcome in the same transaction as the stock deduction. A retry can then return the recorded outcome. A version column serves a different purpose. Comparing and incrementing it detects stale updates, and a repeated request can still deduct again if it reads the new version.

**Serialize the cache and database steps when ordering matters.** A proposed synchronous approach is to use one Redisson lock per ticket item across all participating writers.

1. Acquire the lock before accessing Redis, with a bounded wait. If acquisition times out, return before changing stock.
2. Check and deduct Redis stock, then perform the MySQL deduction. For CAS, pass the Redis stock from before the deduction as the expected MySQL value.
3. Keep the lock until the MySQL operation finishes, including its commit or rollback, and release it in a `finally` block.

The wait limit controls how long a request waits to acquire the lock. The lock must remain valid through the database operation for requests to stay serialized. A MySQL failure after a Redis deduction still requires reconciliation. [Redisson locks](https://redisson.pro/docs/data-and-services/locks-and-synchronizers/)

## Source code

- [TicketOrderController](../../ddd-controller/src/main/java/com/ddd/controller/http/TicketOrderController.java)
- [TicketOrderAppServiceImpl](../../ddd-application/src/main/java/com/ddd/application/service/order/impl/TicketOrderAppServiceImpl.java)
- [TicketOrderJPAMapper](../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/mapper/TicketOrderJPAMapper.java) and [TicketOrderRepositoryImpl](../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/repository/TicketOrderRepositoryImpl.java)
- [StockOrderCacheService](../../ddd-application/src/main/java/com/ddd/application/service/order/cache/StockOrderCacheService.java) and [WarmupDataBeforeEvent](../../ddd-application/src/main/java/com/ddd/application/cronjob/WarmupDataBeforeEvent.java)
