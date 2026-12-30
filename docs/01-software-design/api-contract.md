# API contract

Every HTTP endpoint in the application. Local base URL: `http://localhost:1122` (`ddd-start/src/main/resources/application.yml`).

Behaviour was checked on 2026-12-26 against a running instance, except where marked "from code".

## 1. Endpoints

Source: `ddd-controller/src/main/java/com/ddd/controller/http/TicketDetailController.java`

| Method and path | Reads from |
| --- | --- |
| `GET /ticket/no-cache/{ticketId}/detail/{detailId}` | MySQL |
| `GET /ticket/l2-cache/{ticketId}/detail/{detailId}` | Redis, then MySQL |
| `GET /ticket/distributed-lock-l2-cache/{ticketId}/detail/{detailId}` | Redis, then MySQL under a lock |
| `GET /ticket/ping/java` | Nothing. Waits 1 s, returns `{"status":"OK"}` (from code) |

Actuator endpoints are under `/actuator`; all of them are exposed.

**`ticketId` is ignored.** Only `detailId` selects the row, so `/ticket/l2-cache/7/detail/1` and `/ticket/l2-cache/1/detail/1` return the same ticket.

## 2. Success response

Envelope: `ddd-controller/src/main/java/com/ddd/controller/model/vo/ResultMessage.java`

```json
{
  "success": true,
  "message": "success",
  "code": 200,
  "timestamp": 1798277931726,
  "result": {
    "id": 1,
    "name": "Vé Sự Kiện 12/12 - Hạng Phổ Thông",
    "stockInitial": 1000,
    "stockAvailable": 1000,
    "priceOriginal": 100000,
    "priceFlash": 10000,
    "saleStartTime": "2024-12-12T00:00:00",
    "saleEndTime": "2024-12-12T23:59:59",
    "status": 1,
    "activityId": 1,
    "stockPrepared": false
  }
}
```

`timestamp` is in milliseconds. `status`: 0 inactive, 1 active, 2 deleted (`ddd-domain/src/main/java/com/ddd/domain/model/entity/TicketDetail.java`).

## 3. When something goes wrong

| Case | HTTP | Body |
| --- | --- | --- |
| Ticket does not exist | **200** | `ResultMessage` with `"success": true, "result": null` |
| `detailId` is not a number | 400 | Spring default error |
| Unknown path | 404 | Spring default error |
| Lock not acquired in 1 s and cache still empty | 503 | `{"success":false,"code":503,"message":"Ticket 1 is busy, please retry"}` (from code) |

The 503 comes from `ddd-controller/src/main/java/com/ddd/controller/exception/TicketExceptionHandler.java`.

## 4. Known gaps

- A missing ticket looks like a success. Clients must check `result` for null.
- Errors have three shapes: `ResultMessage`, the 503 map (no `timestamp` or `result`), and Spring's default.
- `ResultCode` defines many codes, but no endpoint uses them (`ddd-controller/src/main/java/com/ddd/controller/model/enums/ResultCode.java`).

## 5. Level 1 stock deduction (experimental, from code)

`GET /orders/{ticketId}/{quantity}/level1` **changes inventory**.
`ticketId` is the `ticket_item.id` (a Java `Long`), and `quantity` is a Java
`int`. The path runs through `TicketOrderController`, the application and
domain services, the repository adapter, and `TicketOrderJPAMapper`.

The application first reads available stock from MySQL. If the read
shows enough stock, a transactional update subtracts the quantity and
sets `updated_at` where the item ID matches and `stock_available >= quantity`.
The update returns an affected-row count. HTTP 200 carries the JSON
boolean `true` when a row is affected, or `false` for insufficient stock,
a zero-row update, or a caught exception. Spring rejects nonnumeric path
parameters with HTTP 400. This operation creates no order or reservation.

| Current risk | Proposed change |
| --- | --- |
| GET mutates inventory. A repeat request can apply another deduction. | Move the mutation to POST. Treat retry safety as a separate requirement. |
| If MySQL commits and the response is lost, a retry from the same user or session can deduct again. | Give each purchase attempt a client-generated idempotency key. Reuse it on retries and generate a new key for each new purchase. Scope it to the authenticated user, enforce uniqueness in MySQL, and store the payload and outcome in the same transaction as the deduction. Replay the recorded outcome for a matching retry. Return HTTP 409 if the same key is reused with a different item or quantity. |
| The initial SELECT can become stale and adds a round trip. InnoDB serializes updates targeting the same item row, so hot items can cause lock waits. | Retain the conditional UPDATE and consider removing the pre-read. Measure row-lock waits and connection-pool pressure before changing the locking strategy. |
| Negative quantities can increase stock. Zero does not represent a purchase. | Reject nonpositive quantities before accessing the database and enforce the positive-quantity rule at the write boundary. |
| A successful write can leave cached stock stale. | Invalidate Redis and propagate local cache eviction after commit. Keep the database authoritative for stock deductions. |
| HTTP 200 with `false` conflates stock rejection with database failures. | Define distinct outcomes for invalid input, unavailable stock and transient database errors. Retry transient errors only with the same operation key. |

See the [planned JMeter checks](../05-performance-testing/load-testing-methodology.md#level-1-stock-deduction-jmeter-plan) and the [booking roadmap](../00-product/roadmap.md).
Full booking, order persistence and payments are planned.
