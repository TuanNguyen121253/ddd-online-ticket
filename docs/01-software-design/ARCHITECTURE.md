# `ddd-online-ticket`: Architecture

How the code is organised today. The code is the source of truth; each statement names the file that proves it. Java paths are shortened to `module: package/Class`, where the package starts after `com.ddd.<module>`.

Related: [object layers](./object-layer-architecture.md) · [API contract](./api-contract.md) · [data model](./data-model.md) · [domain dependency problem](./domain-dependency-problem.md)

## 1. Status: what exists and what is planned

| Capability | Status | Evidence |
| --- | --- | --- |
| Ticket detail read from MySQL | Exists | `ddd-controller: http/TicketDetailController` |
| Redis L2 cache (cache-aside) | Exists | `ddd-application: service/cache/TicketDetailCacheService` |
| Redisson lock on a cache miss | Exists | same class |
| L1 local cache (**Guava**) in front of locked L2 flow | Exists | `ddd-application: service/cache/TicketDetailCacheService` (`ticketDetailLocalCache`) |
| Cache and lock metrics (L1 + L2 + lock) | Exists | `ddd-application: service/cache/TicketCacheMetrics` |
| Java 21 Virtual Threads | Enabled | `spring.threads.virtual.enabled: true` in `ddd-start/src/main/resources/application.yml` |
| Centralized logging (ELK Stack + Logback TCP) | Exists | `ddd-start/src/main/resources/logback-spring.xml` (`LOG_STASH` appender to `localhost:5044`) + `environment/docker-compose-dev.yml` |
| Resilience4j | Configured, **protects no endpoint** | Included in `pom.xml` and configured in `ddd-start/src/main/resources/application.yml`, but not currently used on `TicketDetailController` or any other endpoint |
| Cross-instance L1 invalidation (Redis Pub/Sub) | Planned | [Roadmap](../00-product/roadmap.md); L1 entries currently expire only by 10-minute write TTL |
| Cache expiry (TTL) and "not found" caching in L2 | Planned | "TODO" comments in `TicketDetailCacheService` (`loadAndCache`) |
| Level 1 stock deduction | Experimental | HTTP controller → application service → domain service → repository adapter → MySQL. [API contract](api-contract.md#5-level-1-stock-deduction-experimental-from-code) |
| Booking, order persistence, payment | Planned | Schema tables exist. See [data model](data-model.md). |
| Messaging (Kafka or RabbitMQ) | Planned | [Roadmap](../00-product/roadmap.md); no dependency in any `pom.xml` |
| Automated tests | None | No `src/test` in any module |

## 2. Modules and dependencies

Java 21, Spring Boot 3.3.5, five Maven modules (`pom.xml`). An arrow means "depends on".

```text
ddd-start ──► ddd-controller ──► ddd-application ──► ddd-infrastructure ──► ddd-domain
                                        └───────────────────────────────────────▲
```

| Module | Declares | Source |
| --- | --- | --- |
| `ddd-start` | `ddd-controller`, `micrometer-registry-prometheus`, `logstash-logback-encoder` | `ddd-start/pom.xml` |
| `ddd-controller` | `ddd-application` | `ddd-controller/pom.xml` |
| `ddd-application` | `ddd-domain`, `ddd-infrastructure`, `com.google.guava:guava` | `ddd-application/pom.xml` |
| `ddd-infrastructure` | `ddd-domain`, MySQL driver, Spring Data Redis, Redisson 3.17.1, fastjson | `ddd-infrastructure/pom.xml` |
| `ddd-domain` | `spring-boot-starter-data-jpa` | `ddd-domain/pom.xml` |

**Every module also inherits** web, AOP, Actuator, Resilience4j and Lombok, because the root `pom.xml` lists them under `<dependencies>`, not only `<dependencyManagement>`.

Two consequences:

- **The domain is not isolated.** The module arrows point the right way, but framework libraries reach the domain. See [domain dependency problem](./domain-dependency-problem.md).
- **`ddd-application` may call `ddd-infrastructure` directly.** This is a deliberate simplification. Strict DDD would put the cache and lock interfaces in an inner layer.

fastjson is declared, but only commented-out code refers to it (`ddd-infrastructure: cache/redis/impl/RedisInfrasServiceImpl`).

## 3. Request flows

All four endpoints are in `ddd-controller: http/TicketDetailController`. They look up `detailId`; **`ticketId` is accepted but ignored**.

Shared path: `TicketDetailController` → `TicketDetailAppServiceImpl` → `TicketDetailCacheService` → (flow below) → `TicketDetailMapper.toDTO` → `ResultUtil.data`.

A database read is always `TicketDetailDomainServiceImpl` → `TicketDetailRepository` → `TicketDetailRepositoryImpl` → `TicketDetailJPAMapper` → MySQL.

### 3.1 `/ticket/no-cache/{ticketId}/detail/{detailId}`

Reads the database every time.

### 3.2 `/ticket/l2-cache/{ticketId}/detail/{detailId}`

1. Read `PRO_TICKET:ITEM:{id}` from Redis. On a hit, return it.
2. On a miss, read the database, store the result without a TTL, and return it.

This is **cache-aside**, not read-through: the application loads the data and fills the cache itself. If a popular key is missing, many requests can reach the database at once.

### 3.3 `/ticket/distributed-lock-l2-cache/{ticketId}/detail/{detailId}`

```text
read Redis ── hit ──► return (no lock used)
   │ miss
   ▼
tryLock("PRO_LOCK_KEY_ITEM{id}", wait 1 s, lease 5 s)
   ├─ acquired ─► read Redis again ── hit ──► return
   │                   └─ miss ─► read MySQL ─► store in Redis ─► return
   └─ timed out ─► read Redis again ── hit ──► return
                       └─ miss ─► TicketBusyException ─► HTTP 503
```

The lock is released in `finally`, only by the request that owns it. A database load longer than 5 s would outlive the lock.

### 3.4 `/ticket/l1-l2-cache/{ticketId}/detail/{detailId}`

```text
read Guava L1 (in-memory) ── hit ──► return (no Redis or lock used)
   │ miss
   ▼
Flow 3.3 (Redis L2 ──► Redisson tryLock ──► MySQL)
   │ non-null result
   ▼
put into Guava L1 (max 1,000 entries, 10 min write TTL, concurrencyLevel 12) ──► return
```

- **Staleness trade-off:** Each JVM instance holds its own Guava L1 copy for up to 10 minutes with no cross-instance invalidation yet. Cached `TicketDetail` instances are shared across threads and must not be mutated; never make stock-deduction decisions from this cache.
- **L1 expiry stampede:** When an L1 entry expires after 10 minutes, concurrent requests fall back to Redis L2 (not MySQL), so Redis absorbs the burst without lock contention.

Source for 3.1 to 3.4: `ddd-application: service/cache/TicketDetailCacheService`. The 503 comes from `ddd-controller: exception/TicketExceptionHandler`.

## 4. What is in each module

### `ddd-start`: bootstrap

| Item | Role |
| --- | --- |
| `com.ddd.StartApplication` | Starts Spring; scans `com.ddd` for beans, repositories and entities; enables scheduling |
| `com.ddd.config.RuntimePoolMonitor` | Logs the limits in force at startup, then `[Live]` and `[Alert]` lines every second under traffic |
| `application.yml` | Port 1122, Java 21 Virtual Threads enabled (`spring.threads.virtual.enabled: true`), Tomcat fallback (`max: 200`, `min-spare: 50`, `accept-count: 2000`, `mbeanregistry.enabled: true`), Hikari pool 100, `ddl-auto: none`, Redis `127.0.0.1:6319` |
| `logback-spring.xml` | Routes `INFO+` logs to `CONSOLE` and async TCP JSON (`LOG_STASH` to `localhost:5044` with `mv_*` schema for Logstash/Elasticsearch) |

Lettuce uses one shared connection. There is no pool: that needs `commons-pool2`, which is not in the dependency tree.

### `ddd-controller`: HTTP

| Item | Role |
| --- | --- |
| `http/TicketDetailController` | Ticket endpoints (no-cache, L2, locked L2, L1+locked L2) and a ping. No parameter validation |
| `exception/TicketExceptionHandler` | Maps `TicketBusyException` to HTTP 503 |
| `model/vo/ResultMessage` | Response envelope |
| `model/enums/ResultCode`, `ResultUtil` | Codes and envelope builders. `ResultUtil` is a helper class, not an enum |

### `ddd-application`: use cases

| Item | Role |
| --- | --- |
| `service/ticket/TicketDetailAppService` and `impl/` | One method per read flow |
| `service/cache/TicketDetailCacheService` | Multi-level cache (Guava L1 + Redis L2) and Redisson lock orchestration |
| `service/cache/TicketCacheMetrics` | Micrometer counters/timers and Guava `CacheStats` registration; prints `[Cache]` lines |
| `exception/TicketBusyException` | Lock not acquired and cache still empty. Contains no HTTP detail |
| `mapper/TicketDetailMapper`, `model/TicketDetailDTO` | Entity to DTO |

### `ddd-domain`: core

| Item | Role |
| --- | --- |
| `model/entity/TicketDetail` | Data and JPA mapping. **Holds no business rules yet** |
| `repository/TicketDetailRepository` | Persistence contract: `findById` |
| `service/TicketDetailDomainService` and `impl/` | Delegates to the repository; returns `null` when nothing is found |

### `ddd-infrastructure`: technical adapters

| Item | Role |
| --- | --- |
| `persistence/repository/TicketDetailRepositoryImpl` | Implements the domain contract |
| `persistence/mapper/TicketDetailJPAMapper` | Spring Data JPA repository. Its three custom methods are not called |
| `cache/redis/RedisInfrasService` and `impl/` | Redis access. Only `setObject` and `getObject` are called |
| `config/RedisConfig` | String keys, JSON values, `LocalDateTime` support |
| `distributed/redisson/RedisDistributedService`, `RedisDistributedLocker` and `impl/` | Lock factory and lock. `tryLockWatchdog` exists but is not called |
| `distributed/redisson/config/RedissonConfig` | Creates the `RedissonClient` |

## 5. Spring stereotypes

Intended convention: `@Service` for business and use-case classes, `@Component` for technical adapters, `@Repository` for persistence. They all register a bean; `@Repository` also enables exception translation.

| Class | Convention | Code today |
| --- | --- | --- |
| `RedisInfrasServiceImpl` | `@Component` | `@Component` |
| `RedisDistributedLockerImpl` | `@Component` | **`@Service`**, although its Javadoc says `@Component` |
| `TicketDetailRepositoryImpl` | `@Repository` | **`@Service`** |

## 6. Layering violations

| # | Violation | Where | Status |
| --- | --- | --- | --- |
| 1 | Domain depends on JPA and Hibernate | `ddd-domain/pom.xml`, `TicketDetail` | Open: [analysis and fix](./domain-dependency-problem.md) |
| 2 | Domain depends on Spring, and inherits the web stack | `TicketDetailDomainServiceImpl`, root `pom.xml` | Open: same document |
| 3 | The domain entity is also the Redis and Guava L1 payload, so renaming a field changes the cache format and shared objects must not be mutated | `TicketDetailCacheService` | Open |
| 4 | Application depends on infrastructure | `TicketDetailCacheService` | Accepted simplification |

## 7. Why the repository is split across two modules

`ddd-domain` states what it needs (`TicketDetailRepository`); `ddd-infrastructure` decides how (`TicketDetailRepositoryImpl`). This keeps the module dependency pointing inward and avoids a cycle.

It does **not** yet make persistence replaceable without touching the domain, because `TicketDetail` itself carries JPA annotations.
