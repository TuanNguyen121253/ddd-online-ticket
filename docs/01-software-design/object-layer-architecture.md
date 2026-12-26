# Object layers

Which object belongs to which layer, and where it may travel. See [architecture](./ARCHITECTURE.md) for the modules.

## 1. Status

| Object | Purpose | Status | Class |
| --- | --- | --- | --- |
| Entity | Business data with an identity | Exists | `ddd-domain/src/main/java/com/ddd/domain/model/entity/TicketDetail.java` |
| DTO | Data leaving the application layer | Exists | `ddd-application/src/main/java/com/ddd/application/model/TicketDetailDTO.java` |
| VO (**View** Object) | HTTP response envelope | Exists | `ddd-controller/src/main/java/com/ddd/controller/model/vo/ResultMessage.java` |
| Command | Input that changes state | Not in the code | none |
| Query | Input for a complex read | Not in the code | none |
| Value Object | Immutable domain value, such as money | Not in the code | none |
| Persistence entity | Table mapping, separate from the domain | Not in the code; [proposed](./domain-dependency-problem.md) | none |

"VO" can also mean Value Object in DDD. In this project the `vo` package means **View Object**. Write "Value Object" in full.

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

1. Controllers return a DTO inside `ResultMessage`, never an entity.
2. DTOs hold data only.
3. Mapping happens in the application layer, in a mapper class.

**Planned, for the first write use case**

These are design rules, not existing code.

4. Name a Command after the intent, such as `PlaceOrderCommand`. The controller builds it from the request body; the application service receives it.
5. Use a Query object only when a read has several filters. One ID stays a plain parameter.
6. Put stock and sale-window rules in the domain, not in the application service.
