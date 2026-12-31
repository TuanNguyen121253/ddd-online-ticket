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

**Why stock previously went straight to zero.** The repository logged `ticketId=1, oldStockAvailable=1000, orderQuantity=1` but passed `oldStockAvailable` as the quantity. The first matching update calculated `1000 - 1000`. The current repository passes `orderQuantity`, so the same first update calculates `1000 - 1`.

## 3. Redis GET and SET followed by MySQL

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

## Reading the JMeter results

- **Use a positive quantity.** These learning routes accept a Java `int` without a positive-quantity check. A negative quantity can increase stock. The routes use GET and carry no purchase identifier, so retries can deduct again.
- **Check the item and the starting values.** Startup warmup attempts to populate Redis for items `3` and `4` using the ticket-detail cache service. The Redis stock key can be absent for other items such as `1`. With a missing key, the Java GET path fails while unboxing the value, and the Lua path fails when comparing the missing stock with the quantity. The application catches the errors and returns `false`.
- **Count response bodies.** HTTP 200 can carry either `true` or `false`. For the CAS route, `false` can mean a stale read, insufficient stock, or a caught error. With 200 threads and two loops, one sampler per loop makes 400 attempts. If only 145 return `true` for quantity 1 and there are no other writes, MySQL stock falls from `1000` to `855`. There is no once-per-user rule.

## Source code

- [TicketOrderController](../../ddd-controller/src/main/java/com/ddd/controller/http/TicketOrderController.java)
- [TicketOrderAppServiceImpl](../../ddd-application/src/main/java/com/ddd/application/service/order/impl/TicketOrderAppServiceImpl.java)
- [TicketOrderJPAMapper](../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/mapper/TicketOrderJPAMapper.java) and [TicketOrderRepositoryImpl](../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/repository/TicketOrderRepositoryImpl.java)
- [StockOrderCacheService](../../ddd-application/src/main/java/com/ddd/application/service/order/cache/StockOrderCacheService.java) and [WarmupDataBeforeEvent](../../ddd-application/src/main/java/com/ddd/application/cronjob/WarmupDataBeforeEvent.java)
