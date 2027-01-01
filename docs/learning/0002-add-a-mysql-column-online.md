# 0002 · Add a MySQL column while the application is online

Use **Flyway** to track and deploy versioned SQL. Use **MySQL's native `ALGORITHM=INSTANT`** when the exact operation and table support it. Apply a backward-compatible schema change while the old application serves traffic, then roll out the application that uses the column. Flyway records the change. MySQL controls how the change runs and what it locks. [Flyway migrations](https://documentation.red-gate.com/flyway/flyway-concepts/migrations) · [MySQL online DDL](https://dev.mysql.com/doc/refman/8.0/en/innodb-online-ddl-operations.html)

This note uses an optional `ticket_item.sale_label` column as a worked example. A missing value means there is no label to display. Existing rows can keep that value, so this example needs no backfill.

## Starting point in this repository

- The development Compose stack uses `mysql:8.0`. Its init script creates `vetautet.ticket_item` with InnoDB and loads example data. Docker runs the script when it initializes a fresh data directory. Editing the script and restarting a container with an existing volume leaves that database's schema as it was. [Compose](../../environment/docker-compose-dev.yml) · [Init SQL](../../environment/mysql/init/ticket_init.sql) · [MySQL Docker image](https://hub.docker.com/_/mysql)
- Hibernate uses `spring.jpa.hibernate.ddl-auto: none`. Keep this setting when adopting a migration tool. [Application configuration](../../ddd-start/src/main/resources/application.yml)

## Files to update for a real change

| File or location | Change |
| --- | --- |
| `ddd-start/src/main/resources/db/migration/V1__baseline_schema.sql` | Proposed first migration for Flyway adoption. Capture the verified existing schema so a new, empty environment can build it. Keep demo data in a separate local seed step. |
| `ddd-start/src/main/resources/db/migration/V2__add_ticket_item_sale_label.sql` | Proposed migration for the new column. Use the next available migration version when implementing it. |
| Deployment workflow | Add a single Flyway CLI job before the rolling app deployment. Point it at the versioned SQL directory and the target writer database. Pin the Flyway version and supply migration credentials via deployment secrets. This design keeps DDL privileges on the migration account. |
| [`environment/mysql/init/ticket_init.sql`](../../environment/mysql/init/ticket_init.sql) and [`environment/docker-compose-dev.yml`](../../environment/docker-compose-dev.yml) | When local development switches to Flyway, coordinate bootstrap so Flyway owns the table DDL and local demo rows load after migrations. Keep one source for the table definitions. |
| [`TicketDetail.java`](../../ddd-domain/src/main/java/com/ddd/domain/model/entity/TicketDetail.java) | If Java uses the column, map it as a nullable `String saleLabel` with `@Column(name = "sale_label", length = 64)`. A database-only column can stay outside the entity. |
| [`TicketDetailDTO.java`](../../ddd-application/src/main/java/com/ddd/application/model/TicketDetailDTO.java) and [`TicketDetailMapper.java`](../../ddd-application/src/main/java/com/ddd/application/mapper/TicketDetailMapper.java) | Update the DTO and check both mapping methods if the value belongs in ticket detail responses. |
| [`TicketDetailCache.java`](../../ddd-application/src/main/java/com/ddd/application/model/cache/TicketDetailCache.java) and [`RedisInfrasServiceImpl.java`](../../ddd-infrastructure/src/main/java/com/ddd/infrastructure/cache/redis/impl/RedisInfrasServiceImpl.java) | Check mixed-version cache reads when the entity gains a field. Old entries lack the property, and old readers may reject new JSON. If the formats are incompatible, use versioned detail-cache keys or deploy compatible readers before writing the new format. |

A standalone CLI job needs no Flyway dependency in the app. If using Spring Boot startup migrations for local development, configure the Flyway MySQL module in the bootstrap runtime and use the same migration files. Keep the production job as the sole production migration runner. [Spring Boot 3.3 database initialization](https://docs.spring.io/spring-boot/3.3/how-to/data-initialization.html)

## Worked example

Run this example on a disposable staging database first. The migration connection should already point at the intended `vetautet` schema.

```sql
-- Example lock-wait budget for this migration session, in seconds
SET SESSION lock_wait_timeout = 5;

ALTER TABLE ticket_item
    ADD COLUMN sale_label VARCHAR(64) NULL,
    ALGORITHM=INSTANT;
```

`ALGORITHM=INSTANT` requires MySQL 8.0.12 or later for adding a column, and versions before 8.0.29 require the column to be appended at the end. Eligibility also depends on the table, for example on its row format and indexes. An explicit `INSTANT` request fails if MySQL cannot use it. Omit the `LOCK` clause for this example because instant DDL only accepts the default lock setting. [MySQL column operations](https://dev.mysql.com/doc/refman/8.0/en/innodb-online-ddl-operations.html) · [ALTER TABLE](https://dev.mysql.com/doc/refman/8.0/en/alter-table.html)

## Deploy while users are active

```mermaid
flowchart TD
    A["Old app serves traffic"] --> B["Flyway adds the nullable column"]
    B --> C{"Migration and health checks pass?"}
    C -->|Yes| D["Roll out new app instance by instance"]
    C -->|No| E["Pause deployment and inspect schema and locks"]
    D --> F["Old and new app versions briefly coexist"]
    F --> G["Enable use of the new column after compatibility checks"]
    E --> H["Keep the old app version in service"]
```

A rolling app deployment needs enough healthy instances behind a load balancer to carry traffic as instances are replaced. With one app instance, the database change and the application restart have separate availability risks. [Repository NGINX setup](../04-devops-observability/high-consistency/multi-instance-nginx-setup.md)

1. **Prepare and rehearse.** Check `SELECT VERSION()` and `SHOW CREATE TABLE ticket_item` on the intended target. Review table size, indexes, foreign keys, and long-running transactions. Rehearse with realistic traffic and verify backup or point-in-time recovery. Test old reads, stock deductions, and inserts against the expanded schema. Check external consumers for positional inserts or code that depends on the shape of `SELECT *`.
2. **Baseline once if adopting Flyway.** Compare the existing schema against the reviewed V1 definition. Run Flyway's explicit `baseline` at version 1 only on an existing database confirmed to match V1. An empty database should run V1 and then V2 through `migrate`. Inspect each target with `flyway info` before deployment so the migration job applies the expected pending files. [Flyway baselines](https://documentation.red-gate.com/fd/baselines-273973441.html)
3. **Expand the schema.** Run the versioned migration once against the writer during a lower-traffic window, away from a ticket-sale peak. Keep serving requests with the old app. Monitor metadata lock waits, request latency, application errors, and replica lag where applicable. On a lock timeout or signs of queuing, halt the rollout and diagnose the blocker before retrying.
4. **Verify, then deploy.** Check the column with `SHOW COLUMNS FROM ticket_item WHERE Field = 'sale_label'`. Check Flyway history and confirm that any read replicas used by the app have the change. Smoke-test reads and stock deductions on staging or a dedicated test item. Then roll out the nullable mapping while healthy instances continue serving traffic. Test reads across old and new cache payloads during the rollout.
5. **Backfill or tighten constraints only if the real feature needs it.** Deploy writers that populate the new column and retire old writers that can omit it. Backfill in small, committed primary-key ranges with a predicate such as `WHERE sale_label IS NULL` so retries preserve values already written. Monitor lag and load, verify that no required values are missing, and assess any `NOT NULL` constraint or index as a separate migration with its own lock and rebuild profile. [MySQL online DDL operations](https://dev.mysql.com/doc/refman/8.0/en/innodb-online-ddl-operations.html)

### What can block requests during an instant change?

```mermaid
sequenceDiagram
    participant A as Existing transaction
    participant M as Flyway session
    participant B as New ticket request
    Note over A: Transaction has used ticket_item and is still open
    Note over M: ALTER waits for an exclusive metadata lock
    Note over B: A new query can queue behind the waiting ALTER
    Note over M: If the lock wait times out, ALTER gives up
    Note over B: Queued traffic can proceed once the pending lock is gone
```

An instant change avoids a table rebuild. It still needs a metadata lock, and a waiting exclusive lock can delay fresh requests. The example's `lock_wait_timeout` bounds each metadata lock attempt on that connection. Choose a value based on the service's latency budget and rehearsal results. Inspect waiting and blocking sessions through `sys.schema_table_lock_waits`. [MySQL DDL concurrency](https://dev.mysql.com/doc/refman/8.0/en/innodb-online-ddl-performance.html) · [Lock wait timeout](https://dev.mysql.com/doc/refman/8.0/en/server-system-variables.html#sysvar_lock_wait_timeout) · [Metadata lock wait view](https://dev.mysql.com/doc/refman/8.0/en/sys-schema-table-lock-waits.html)

If MySQL rejects `INSTANT`, stop and inspect why. Rehearse a supported native online operation if its cost fits the traffic budget. For a large rebuild, evaluate an online schema change tool such as Percona's `pt-online-schema-change`. It copies rows in chunks, uses triggers to mirror writes, and swaps the tables. Check foreign keys, existing triggers, disk capacity, replicas, and cutover locks before choosing it. A planned maintenance window is appropriate when the tested options exceed the service's acceptable disruption. [Percona Toolkit](https://docs.percona.com/percona-toolkit/pt-online-schema-change.html)

### Roll back the application if needed

After a successful additive migration, roll back the application and leave the nullable column and its data in place. MySQL `ALTER TABLE` implicitly commits. Application rollback does not undo it. If the migration itself fails, inspect both the actual schema and Flyway history before any retry or history repair. Flyway `repair` changes its history table. Any schema cleanup is separate. [MySQL implicit commits](https://dev.mysql.com/doc/refman/8.0/en/implicit-commit.html) · [Flyway repair](https://documentation.red-gate.com/flyway/reference/commands/repair)
