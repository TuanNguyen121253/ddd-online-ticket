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

## 5. Planned

Booking and order endpoints. See the [roadmap](../00-product/roadmap.md). No contract is defined yet.
