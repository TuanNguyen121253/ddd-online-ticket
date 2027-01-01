# JMeter stock deduction results

The guarded MySQL decrement applied all 200 deductions in the reported run. The CAS variants applied fewer deductions, and Redis Lua followed by MySQL CAS applied only one or two. The comparison uses the reported final MySQL stock.

## Test setup

| Setting | Value |
| --- | --- |
| JMeter threads | 100 |
| Time setting | 1 second, interpreted here as thread ramp-up |
| Loops and requests | 2 loops, 1 request per thread per loop, 200 requests total |
| Purchase attempts intended by the test | 100, with each thread submitting twice |
| Starting MySQL stock and quantity per request | 1,000 in stock, 1 per request |
| Starting Redis stock for cache-backed runs | Expected to match MySQL at 1,000. The starting Redis value was not captured in the supplied results. |

The order endpoints do not associate a purchase ID with the two requests. One successful deduction per thread would leave 900 tickets. The 200 HTTP requests can each deduct stock independently. The one-second setting does not establish elapsed run time or throughput.

## Result matrix

| Access path | Deduction strategy | Reported MySQL stock remaining | Deductions from 1,000 | Interpretation |
| --- | --- | ---: | ---: | --- |
| Direct MySQL | Guarded relative decrement | **800** | **200** | Each update subtracts from the current row while sufficient stock remains. |
| Direct MySQL | CAS using a MySQL read | **800–999** stated range. Around **950** at the reported usual upper end of deductions. | **1–200** across the stated range. Usually up to about **50**. | Concurrent reads can produce the same expected stock. A stale CAS affects zero rows and the request ends without a retry. |
| Redis GET and SET → MySQL | CAS using Redis stock before deduction | **800–999** stated range. About **970–980** when 20–30 deductions succeeded. | **1–200** across the stated range. Reported usual upper end **20–30**. | Separate Redis commands can lose counter updates. MySQL also rejects requests whose Redis snapshot does not match its row. |
| Redis Lua → MySQL | CAS using Redis stock before deduction | **998–999** | **1–2** | Lua orders the Redis deductions. MySQL can receive them in a different order and reject a CAS needed by later requests. |

The wide CAS ranges are supplied scenario ranges. A run can also finish at 1,000 if every update fails. The usual upper ends are approximate observations. Establishing a throughput limit would require measured timings and repeat runs. The supplied results include no raw JMeter samples, timings, or exact build identifiers. The two cache-backed CAS rows describe the test variants reported here. The [current controller](../../../ddd-controller/src/main/java/com/ddd/controller/http/TicketOrderController.java) exposes the direct MySQL variants and cache-backed relative decrement variants.

## Why the CAS variants apply fewer deductions

**Direct MySQL CAS.** If A and B both read 1,000, one update can change it to 999. The other update still expects 1,000 and affects zero rows. The next request that reads 999 can succeed, which explains why the total varies with how much requests overlap. With the relative decrement, both requests can deduct one unit because the condition checks whether the current stock is sufficient. [MySQL stock update predicates](../../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/persistence/mapper/TicketOrderJPAMapper.java)

**Redis GET and SET followed by CAS.** Two requests can read the same Redis value and write back the same decrement, losing a counter update. They also submit the same expected stock to MySQL, where at most one can apply that particular transition. Redis and MySQL can drift further when requests reach MySQL out of order or a MySQL write fails after a Redis deduction. The observed 20–30 deductions do not identify Redis-to-MySQL latency as the cause. [Redis stock deduction code](../../../ddd-application/src/main/java/com/ddd/application/service/order/cache/StockOrderCacheService.java)

**Redis Lua followed by CAS.** This example accounts for a final MySQL stock of 999 even though Redis applies both deductions.

| Step | Action | Redis stock | MySQL stock |
| --- | --- | ---: | ---: |
| 0 | Both stores start at 1,000. | 1,000 | 1,000 |
| 1 | A runs Lua and receives expected stock 1,000. | 999 | 1,000 |
| 2 | B runs Lua and receives expected stock 999. | 998 | 1,000 |
| 3 | B reaches MySQL first. Its CAS expects 999 and affects zero rows. | 998 | 1,000 |
| 4 | A reaches MySQL. Its CAS expects 1,000 and succeeds. | 998 | 999 |

B's rejected update was the step that would have moved MySQL from 999 to 998. Later requests can start from 998 or lower in Redis and continue to miss the MySQL predicate. This can happen even with a fast Lua script because request scheduling and database execution are separate from Redis script execution. The stock counts alone do not establish that Lua was slower than GET and SET.

## What to capture on the next run

- Record the exact revision, endpoint, ticket ID, ramp-up, elapsed duration, and initial and final stock in MySQL and Redis. Start both counters at 1,000 for each cache-backed variant and isolate the ticket from other writes.
- In JMeter, count `true` bodies, `false` bodies, and HTTP or transport errors separately. HTTP 200 alone does not establish a deduction. With quantity 1 and no other writers, compare the successful response count with the decrease in MySQL stock. A lost response can make those counts differ.
- Correlate each request's Redis stock before deduction with its MySQL CAS attempt and affected-row count. Record the two operation timings separately if comparing latency. This can distinguish a stale or mis-seeded counter from a CAS that ran ahead of its predecessor.

See [learning note 0001](../../learning/0001-ticket-order-stock-deduction.md) for the deduction flows and [the JMeter methodology](../load-testing-methodology.md#level-1-stock-deduction-jmeter-plan) for response checks.
