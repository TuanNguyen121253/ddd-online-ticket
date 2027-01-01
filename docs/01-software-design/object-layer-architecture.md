# Object layers

Which object belongs to which layer, and where it may travel. See [architecture](./ARCHITECTURE.md) for the modules.

## 1. Status

| Object | Purpose | Status | Class |
| --- | --- | --- | --- |
| Entity | Business data with an identity | Exists | `ddd-domain/src/main/java/com/ddd/domain/model/entity/TicketDetail.java` |
| DTO | Data leaving the application layer | Exists | `ddd-application/src/main/java/com/ddd/application/model/TicketDetailDTO.java` |
| VO (**View** Object) | HTTP response envelope | Exists | `ddd-controller/src/main/java/com/ddd/controller/model/vo/ResultMessage.java` |
| Response DTO | Payload for a successful stock deduction | Available for a future level | [StockDeductionResponse](../../ddd-controller/src/main/java/com/ddd/controller/model/vo/StockDeductionResponse.java) |
| Use-case outcome | Business result of a stock deduction | Available for a future level | [StockDeductionOutcome](../../ddd-application/src/main/java/com/ddd/application/service/order/StockDeductionOutcome.java) |
| Command | Input that changes state | Not in the code | none |
| Query | Input for a complex read | Not in the code | none |
| Value Object | Immutable domain value that enforces a business rule | Available for a future level | [TicketQuantity](../../ddd-domain/src/main/java/com/ddd/domain/model/vo/TicketQuantity.java) |
| Persistence entity | Table mapping, separate from the domain | Not in the code; [proposed](./domain-dependency-problem.md) | none |

In `ddd-controller`, `model/vo` means **View Object**. In `ddd-domain`,
`model/vo` holds **Value Objects**. Use the full terms when discussing the two layers.

## 2. Where each object may travel

```text
MySQL ─► TicketDetail ─► TicketDetailMapper ─► TicketDetailDTO ─► ResultMessage<TicketDetailDTO> ─► JSON
              ▲
              └──► Redis (stored as JSON)
```

| Object | Infrastructure | Domain | Application | Controller |
| --- | --- | --- | --- | --- |
| `TicketDetail` | yes | yes | yes | **no** |
| `TicketDetailDTO` | no | no | yes | yes |
| `ResultMessage` | no | no | no | yes |

The code follows this table today. Caching the entity itself is a known weakness: a field rename changes the Redis format (`ddd-application/src/main/java/com/ddd/application/service/cache/TicketDetailCacheService.java`).

## 3. Entity to DTO mapping

Source: `ddd-application/src/main/java/com/ddd/application/mapper/TicketDetailMapper.java`

| Entity field | DTO | Note |
| --- | --- | --- |
| `id`, `name`, `stockInitial`, `stockAvailable`, `saleStartTime`, `saleEndTime`, `status`, `activityId` | Same | Copied |
| `isStockPrepared` | Same | JSON name is `stockPrepared`, from the Lombok getter |
| `priceOriginal`, `priceFlash` | `BigDecimal` → `Long` | `longValue()` drops decimals. Safe today: the columns are `BIGINT` |
| `description`, `updatedAt`, `createdAt` | Not exposed | |

A null entity gives a null DTO. A null price would throw `NullPointerException`; both columns are `NOT NULL` (`environment/mysql/init/ticket_init.sql`).

## 4. Rules

**Followed today**

1. Ticket detail endpoints return a DTO inside `ResultMessage`.
2. DTOs hold data only.
3. Mapping happens in the application layer, in a mapper class.

**Planned, for future write use cases**

These are design rules, not existing code.

4. Name a Command after the intent, such as `PlaceOrderCommand`. The controller builds it from the request body; the application service receives it.
5. Use a Query object only when a read has several filters. One ID stays a plain parameter.
6. Put stock and sale-window rules in the domain, not in the application service.

## 5. Stock deduction types

Level 1 still accepts a primitive quantity and returns a boolean. The three
types below are available for a future level. See the [current API contract](./api-contract.md#5-level-1-stock-deduction-experimental-from-code).

1. The application layer can construct `TicketQuantity` when it prepares
   a deduction. The domain value enforces a positive purchase quantity.
   MySQL still checks available stock in the conditional update.
2. The use case can return `StockDeductionOutcome` to report a deduction,
   a missing item, or insufficient stock. These outcomes carry no HTTP status.
3. The controller can map the outcome to an HTTP response. On success, it can
   return the item ID and deducted quantity as `ResultMessage<StockDeductionResponse>`.
