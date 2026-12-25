# `ddd-online-ticket` — System Architecture Guide

This project follows a **Pragmatic Layered Domain-Driven Design (DDD)** architecture across five modules. Dependencies flow linearly downward from the `start` bootstrap module to the isolated `domain` core, using transitive dependencies to assemble the runtime classpath cleanly.

`start` only needs to declare one direct dependency (`controller`), and every other module flows in transitively (`start -> controller -> application -> infrastructure -> domain`).

### What This Dependency Design Means

* **Transitive Assembly (`start -> controller`):** Because `controller` depends on `application`, and `application` depends on both `domain` and `infrastructure`, your `start` module automatically receives the entire application classpath without needing to declare `application`, `domain`, or `infrastructure` individually.
* **Pragmatic Application Layer (`application -> infrastructure`):** Unlike strict Onion Architecture (where `application` cannot see `infrastructure`), your `application` layer directly depends on `infrastructure`. This allows application services (like `TicketDetailCacheService` or `TicketDetailAppServiceImpl`) to directly use technical infrastructure helpers (such as Redis clients, distributed locks, or message producers) alongside domain services.
* **Pure Core (`domain` has zero dependencies):** Your `domain` module remains completely isolated at the center, and `infrastructure` still implements `TicketDetailRepository` via Dependency Inversion (`infrastructure -> domain`).

---

## 1. Module Dependency Design

### Compile-Time Dependency Graph (`A ──► B` means *A depends on B*)

```text
┌───────────────────────┐
│   ddd-start module    │  (Bootstrap & Configuration)
└───────────┬───────────┘
            │
            ▼
┌───────────────────────┐
│ ddd-controller module │  (HTTP / REST Adapter)
└───────────┬───────────┘
            │
            ▼
┌───────────────────────┐
│ddd-application module │  (Use Cases, L2 Cache Orchestration, DTO Mapping)
└────┬─────────────┬────┘
     │             │
     │             ▼
     │  ┌───────────────────────────┐
     │  │ ddd-infrastructure module │  (MySQL JPA, Redis L2 Cache, Redisson Locks)
     │  └─────────────┬─────────────┘
     │                │ implements TicketDetailRepository
     ▼                ▼
┌───────────────────────┐
│   ddd-domain module   │  (Core Entities, Repository Interfaces, Business Rules)
└───────────────────────┘
```

### Architectural Characteristics of This Design
1. **Single-Entry Transitive Wiring:** `ddd-start` depends solely on `ddd-controller`. Through Maven/Gradle transitive dependencies (`ddd-start -> ddd-controller -> ddd-application -> ddd-infrastructure -> ddd-domain`), all five modules are automatically packaged together at runtime.
2. **Pragmatic Application Layer:** Because `ddd-application` depends on both `ddd-domain` and `ddd-infrastructure`, use-case orchestrators (`TicketDetailAppServiceImpl` and `TicketDetailCacheService`) can coordinate domain logic while directly leveraging infrastructure adapters (`RedisInfrasService` and `RedisDistributedService`).
3. **Protected Domain Core:** `ddd-domain` has **zero outgoing dependencies**. Neither HTTP frameworks (`ddd-controller`) nor database/Redis libraries (`ddd-infrastructure`) can leak into core business entities or domain services.

---

## 2. End-to-End Request Flow (`GET /ticket/{ticketId}/detail/{detailId}`)

```text
[Client] ──► TicketDetailController.getTicketDetail (ddd-controller)
                  │
                  ▼
             TicketDetailAppServiceImpl.getTicketDetailById(ticketId) (ddd-application)
                  │
                  ▼
             TicketDetailCacheService.getTicketDetailL2Cache(ticketId) (ddd-application)
                  │
                  ├──► [1. Check L2 Cache] RedisInfrasServiceImpl.getObject (ddd-infrastructure -> Redis)
                  │         └──► CACHE HIT: Return TicketDetail immediately
                  │
                  └──► [2. CACHE MISS] TicketDetailDomainServiceImpl.getTicketDetailById (ddd-domain)
                            │
                            ▼
                       TicketDetailRepository.findById (ddd-domain/repository) ->                             
                            │
                            ▼
                       TicketDetailRepositoryImpl.findById -> TicketDetailJPAMapper.findById (ddd-infrastructure -> MySQL)
                            │
                            └──► [3. Populate L2 Cache] RedisInfrasService.setObject(...) -> Redis
```

---

## 3. Module-by-Module Breakdown

### 3.1 `ddd-start` Module (Bootstrap & Assembly)
The runnable entry point of the application. Contains no business logic; responsible only for launching Spring Boot, loading environment configurations, and emitting runtime load-test telemetry.
* **Direct Dependency:** `ddd-controller` (pulls in `ddd-application`, `ddd-infrastructure`, and `ddd-domain` transitively).
* **Local Execution (IntelliJ IDEA):** Launched via the `Java DDD Online Ticket` Application Run/Debug Configuration (`Java 21 SDK`, `-cp ddd-start`, main class `com.ddd.StartApplication`, working directory set to the repository root `.../ddd-online-ticket`).
* **Packages & Files:**
  * `com.ddd.StartApplication`: Annotated with `@EnableScheduling`, `@SpringBootApplication(scanBasePackages = "com.ddd")`, `@EnableJpaRepositories(basePackages = "com.ddd")`, and `@EntityScan(basePackages = "com.ddd")`.
  * `com.ddd.config.RuntimePoolMonitor`: Annotated with `@Component`. Logs startup configuration limits (`[Config-*]`) for Tomcat, Jackson, HikariCP, JPA, Redis/Redisson, Resilience4j, and JVM/OS file descriptors, samples peak thread/connection usage every `100ms`, and logs 1-second delta telemetry (`[Live]`) and saturation warnings (`[Alert]`) into `app.log` during active traffic.
  * `src/main/resources/application.yml`: Configures server port (`1122`), Tomcat worker threads (`max: 200`) and `mbeanregistry.enabled: true` (exposing `tomcat.threads.*` metrics to Spring Boot Actuator and Prometheus), file logging (`logging.file.name: app.log`, written to the repository root working directory), MySQL datasource (`localhost:3316/vetautet`), JPA/Hibernate settings (`ddl-auto: none`), Jackson pretty-printing, Resilience4j instances, and `spring.data.redis` connection properties (`127.0.0.1:6319`).

---

### 3.2 `ddd-controller` Module (Interface / Web Layer)
Acts as the HTTP/REST adapter that translates external client requests into application service calls and formats outgoing JSON responses.
* **Direct Dependency:** `ddd-application`.
* **Packages & Files:**
  * `http` (`TicketDetailController`): Exposes REST endpoints (`@RestController`), validates incoming request parameters, and delegates execution to `TicketDetailAppService`.
  * `model.vo` (`ResultMessage<T>`): The standard View Object response envelope (`success`, `code`, `message`, `timestamp`, `result`) returned to frontend clients.
  * `model.enums` (`ResultCode`, `ResultUtil`): Centralized status codes and static helper methods (`ResultUtil.success(...)`, `ResultUtil.error(...)`) to construct `ResultMessage` responses consistently.

---

### 3.3 `ddd-application` Module (Use Case & Cache Orchestration Layer)
Coordinates application workflows, multi-level caching strategies, and data transformations. Remains completely **protocol-agnostic** (knows nothing about HTTP or `ResultMessage`).
* **Direct Dependencies:** `ddd-domain`, `ddd-infrastructure`.
* **Packages & Files:**
  * `model` (`TicketDetailDTO`): Data Transfer Object used to carry ticket data safely out of the application layer without exposing raw domain entities.
  * `mapper` (`TicketDetailMapper`): Converts between `TicketDetail` (Domain Entity) and `TicketDetailDTO`.
  * `service` (`TicketDetailAppService`): Interface defining the application use cases available to external adapters.
  * `service.impl` (`TicketDetailAppServiceImpl`): Implements use cases by orchestrating `TicketDetailCacheService` and `TicketDetailMapper`.
  * `service.cache` (`TicketDetailCacheService`): Annotated with `@Service`. Orchestrates the Layer 2 (L2) read-through caching flow (`PRO_TICKET:ITEM:{id}`): checks Redis via `RedisInfrasService` first, falls back to `TicketDetailDomainService` on a cache miss, and writes the result back to Redis.

---

### 3.4 `ddd-domain` Module (Core Business Layer)
The core of the system. Contains pure business entities, business rules, and repository contracts, completely isolated from external frameworks, databases, and Redis.
* **Direct Dependencies:** **None**.
* **Packages & Files:**
  * `model.entity` (`TicketDetail`): Core domain entity representing a ticket detail and encapsulating its intrinsic business state and rules.
  * `repository` (`TicketDetailRepository`): Pure Java interface defining *what* persistence operations the domain requires (e.g., `Optional<TicketDetail> findById(Long id)`), without specifying *how* they are executed.
  * `service` (`TicketDetailDomainService`): Interface defining core domain operations that operate on domain entities.
  * `service.impl` (`TicketDetailDomainServiceImpl`): Annotated with `@Service`. Implements pure domain business logic and interacts with data exclusively through `TicketDetailRepository`.

---

### 3.5 `ddd-infrastructure` Module (Persistence, Cache & Concurrency Adapters)
Provides concrete technical implementations for repository contracts defined in `ddd-domain` and wraps external middleware (MySQL, Redis, Redisson) behind clean interfaces.
* **Direct Dependency:** `ddd-domain`.
* **Packages & Files:**
  * `config.RedisConfig`: Configures `RedisTemplate<Object, Object>` with `StringRedisSerializer` for keys and `Jackson2JsonRedisSerializer` (with `JavaTimeModule`) for values, preventing JDK `SerializationException` and supporting Java 8 `LocalDateTime`.
  * `config.RedissonConfig`: Explicitly registers the singleton `RedissonClient` bean (`destroyMethod = "shutdown"`) connected to Redis.
  * `persistence.mapper` (`TicketDetailJPAMapper`): Spring Data JPA interface (`extends JpaRepository<TicketDetail, Long>`) executing SQL queries against MySQL.
  * `repository` (`TicketDetailRepositoryImpl`): Annotated with `@Repository`. Implements `TicketDetailRepository` by delegating database operations to `TicketDetailJPAMapper`.
  * `cache.redis` (`RedisInfrasService`, `RedisInfrasServiceImpl`): Annotated with `@Component`. Technical adapter wrapping `RedisTemplate` for Layer 2 (L2) distributed caching (`setObject`, `getObject` with `JavaTimeModule` `ObjectMapper` conversion).
  * `lock` (`RedisDistributedService`, `RedisDistributedLocker`, `RedisDistributedLockerImpl`): Annotated with `@Component`. Technical adapter wrapping Redisson `RLock` to provide distributed locking (supporting both fixed-lease and Watchdog auto-renewing `tryLock` overloads) for high-concurrency protection.

---

## 4. Architectural FAQ

### 4.1 Why is `TicketDetailRepositoryImpl` in `ddd-infrastructure` instead of `ddd-domain`?
1. **Technology Isolation:** `TicketDetailDomainServiceImpl` contains pure business rules, so it belongs inside `ddd-domain`. In contrast, `TicketDetailRepositoryImpl` depends on JPA, Hibernate, and MySQL drivers. Placing it inside `ddd-domain` would force `ddd-domain` to depend on `ddd-infrastructure`, creating a circular dependency (`ddd-domain <-> ddd-infrastructure`).
2. **Dependency Inversion Principle (DIP):** Keeping `TicketDetailRepository` in `ddd-domain` and `TicketDetailRepositoryImpl` in `ddd-infrastructure` preserves an acyclic dependency graph (`ddd-application -> ddd-infrastructure -> ddd-domain`) and lets you swap persistence technologies without touching `ddd-domain`.

### 4.2 Why use `@Component` in `ddd-infrastructure` vs. `@Service` in `ddd-application` and `ddd-domain`?
* At runtime, `@Component` and `@Service` both register a Spring bean identically.
* In DDD, **`@Service`** is a semantic marker reserved strictly for classes holding **business logic or use-case orchestration** (`TicketDetailDomainServiceImpl`, `TicketDetailAppServiceImpl`, `TicketDetailCacheService`).
