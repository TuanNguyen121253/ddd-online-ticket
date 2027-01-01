# Data model

Database `vetautet`, MySQL 8.0. The schema comes from `environment/mysql/init/ticket_init.sql`, which runs only when the data directory is empty (`environment/docker-compose-dev.yml`). Hibernate never changes it: `ddl-auto: none` (`ddd-start/src/main/resources/application.yml`).

For column details, read the SQL file. This page covers meaning and ownership.

## 1. Tables

| Table | Purpose | Used by code |
| --- | --- | --- |
| `ticket_item` | Ticket detail: stock, price, sale window | **Yes**, `TicketDetail` |
| `ticket` | Sale event | No |
| `ticket_order_202604` | Orders | No |
| `ticket_order_details_202502` | Passengers and seats in an order | No |
| `payment_transaction` | Payments | No |
| `order_queue` | Order request by token | No |
| `outbox_event` | Events waiting to be published | No |
| `idempotency_key` | Blocks duplicate processing | No |

The seven unused tables are preparation for the planned booking and messaging work ([roadmap](../00-product/roadmap.md)).

## 2. Relationships

No foreign keys are declared. These links are implied by column names and comments:

```text
ticket.id ◄── ticket_item.activity_id
ticket_item.id ◄── ticket_order_details_202502.ticket_item_id
ticket_order_202604.order_number ◄── ticket_order_details_202502.order_number
ticket_order_202604.order_number ◄── payment_transaction.order_number
```

- `[NEED-VERIFY]` `order_queue.ticket_id`: does it refer to `ticket` or `ticket_item`?
- `[NEED-VERIFY]` The order suffixes look like months, but orders use `202604` and order details use `202502`. Is that intended?

## 3. `ticket_item` and `TicketDetail`

Source: `ddd-domain/src/main/java/com/ddd/domain/model/entity/TicketDetail.java`

- Names map from camelCase to snake_case, such as `stockInitial` to `stock_initial`.
- Prices are `BIGINT` in MySQL and `BigDecimal` in Java. The table cannot store decimals.
- `updated_at` has no `ON UPDATE`, so the database does not refresh it on a change.
- `activity_id` has no index. `TicketDetailJPAMapper` has three methods that filter by it, but nothing calls them.

## 4. Before the booking work starts

- Level 1 conditionally updates `ticket_item.stock_available` and `updated_at` by primary key. The stock predicate guards positive deductions under concurrent writes. The operation does not insert order rows or use the existing consumer-oriented `idempotency_key` table. See the [API contract](api-contract.md#5-level-1-stock-deduction-experimental-from-code) for the proposed HTTP retry contract.
- Money types differ: `BIGINT` for tickets, `DECIMAL(10,3)` for orders, `DECIMAL(16,3)` for payments.
