# JMeter stock deduction results

The application logs show two distinct problems. With Redis GET and SET, different requests reused the same starting stock. With Lua, each request received a different starting stock, but the application called MySQL CAS out of order. An isolated Redis and MySQL check reproduced the resulting missed updates.

## Test setup

| Setting | Value |
| --- | --- |
| JMeter threads | 100 |
| Time setting | 1 second, interpreted here as thread ramp-up |
| Loops and requests | 2 loops, 1 request per thread per loop, 200 requests total |
| Purchase attempts intended by the test | 100, with each thread submitting twice |
| Starting MySQL stock and quantity per request | 1,000 in stock, 1 per request |
| Starting Redis stock for cache-backed runs | Unknown for this 100-thread scenario |

The endpoints have no purchase identifier to associate the two requests. One successful deduction per thread would leave 900 tickets. The 200 HTTP requests can each deduct stock independently. The one-second setting gives no elapsed run time or throughput.

## What the evidence supports

| Deduction strategy | Verified behavior | MySQL stock for the 100-thread run |
| --- | --- | --- |
| Guarded relative decrement in MySQL | Each update subtracts from the current row if it has enough stock. In isolation, all 200 unit updates applied and left 800. | **800** was reported. |
| CAS using a MySQL read | If two requests read 1,000, the first matching update leaves 999. The second still expects 1,000 and affects zero rows. The current service makes one attempt per request. | Unverified. |
| Redis GET and SET followed by MySQL CAS | Requests can read the same Redis stock, write back the same decrement, and send duplicate expected values to MySQL. The local application log shows this overlap. | Unverified. |
| Redis Lua followed by MySQL CAS | Lua gives each deduction its own expected stock. The local application log shows later deductions reaching the CAS call first and getting zero affected rows. | Unverified. One or two successful deductions were reproduced with specific update orders. |

The earlier estimates of 50, 20–30, and 1–2 deductions were guesses about the JMeter outcome. The local logs contain examples from runs that used Redis stock of 10,000. No matching JMeter sample file or final stock snapshot was available for the 100-thread scenario. With 200 unit requests and no other writes, 800–1,000 is the arithmetic bound for MySQL stock starting at 1,000. Each successful update reduces it by one. The bound gives no expected success count for any variant.

The [checked-in controller](../../../ddd-controller/src/main/java/com/ddd/controller/http/TicketOrderController.java) exposes direct MySQL CAS and cache-backed relative decrements. The local logs capture the cache-backed CAS variants from a separate run.

## What happened in the local application log

These examples are from `app.log` on January 1, 2027, at UTC+07:00.

- **GET and SET, ticket 3.** At 17:11:55.512 and 17:11:55.516, two handlers each read Redis stock of 10,000 and calculated 9,999. Both then called MySQL CAS with expected stock 10,000. One of those handlers logged zero affected rows at 17:11:56.690. Two requests calculating the same new Redis value explain how separate GET and SET commands can lose a decrement. [Redis stock deduction code](../../../ddd-application/src/main/java/com/ddd/application/service/order/cache/StockOrderCacheService.java)
- **Lua, ticket 4.** Lua produced consecutive transitions starting at 10,000. The repository logged the CAS calls below. The expected value comes from Redis before the request's deduction. [MySQL CAS predicate](../../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/mapper/TicketOrderJPAMapper.java)

| Order in Redis | Redis transition | Time the CAS call was logged | MySQL result logged |
| ---: | --- | --- | --- |
| 1 | 10,000 → 9,999 | 17:11:55.045 | Affected-row count unavailable |
| 2 | 9,999 → 9,998 | 17:11:55.043 | Zero rows |
| 3 | 9,998 → 9,997 | 17:11:55.041 | Zero rows |

The call timestamps show that the application handed the third deduction to the repository before the first. The zero-row warnings confirm that the second and third attempts did not change MySQL. The logs give no MySQL lock or commit order and no separate timings for Lua and GET/SET. Comparing the speed of the Redis methods requires those timings.

## Why MySQL stock can stop falling

The CAS for B expects the stock that A would leave behind. If B runs first, MySQL can reject it while plenty of stock remains. After A succeeds, the update needed to move stock from 999 to 998 has already failed. Redis has moved past it, so the next request can expect 998 while MySQL is still at 999.

```text
Redis order    A: 1,000 → 999    B: 999 → 998    C: 998 → 997
MySQL order    B: rejected      A: 1,000 → 999  C: rejected
Final stock    Redis 997        MySQL 999
```

The isolated check used the repository's Lua script and equivalent SQL from the JPA mapper in disposable Redis 8.12.1 and MySQL 8.0.46 containers. The check deliberately chose the order of the SQL calls.

| Isolated scenario | MySQL CAS order | Affected rows in that order | Final Redis | Final MySQL |
| --- | --- | --- | ---: | ---: |
| GET/SET overlap. A and B both read 1,000. | A, B | 1, 0 | 999 | 999 |
| Lua. Both stores start at 1,000. | A, B | 1, 1 | 998 | 998 |
| Lua. B arrives before A. | B, A, C | 0, 1, 0 | 997 | 999 |
| Lua. C arrives before B. | A, C, B, D | 1, 0, 1, 0 | 996 | 998 |
| Lua. Redis starts at 990 and MySQL starts at 1,000. | A, B | 0, 0 | 988 | 1,000 |

Ordering and starting stock both matter. Lua can produce consecutive values correctly while MySQL rejects them because the requests arrive in a different order or the counters were already out of sync.

## What to capture on the next run

- Record the exact revision, endpoint, ticket ID, ramp-up, elapsed duration, and initial and final stock in MySQL and Redis. Start both counters at 1,000 for each cache-backed variant and isolate the ticket from other writes.
- In JMeter, count `true` bodies, `false` bodies, and HTTP or transport errors separately. HTTP 200 alone does not establish a deduction. With quantity 1 and no other writers, compare the successful response count with the decrease in MySQL stock. A lost response can make those counts differ.
- Correlate each request's Redis stock before deduction with its MySQL CAS attempt and affected-row count. Record the two operation timings separately if comparing latency. This can distinguish a stale or mis-seeded counter from a CAS that ran ahead of its predecessor.

See [learning note 0001](../../learning/0001-ticket-order-stock-deduction.md) for the deduction flows and [the JMeter methodology](../load-testing-methodology.md#level-1-stock-deduction-jmeter-plan) for response checks.
