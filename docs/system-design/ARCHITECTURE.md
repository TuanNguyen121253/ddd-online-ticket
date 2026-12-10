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
┌───────────────────┐
│   start module    │  (Bootstrap & Configuration)
└─────────┬─────────┘
          │
          ▼
┌───────────────────┐
│ controller module │  (HTTP / REST Adapter)
└─────────┬─────────┘
          │
          ▼
┌───────────────────┐
│application module │  (Use Cases, Cache Orchestration, DTO Mapping)
└───┬───────────┬───┘
    │           │
    │           ▼
    │  ┌───────────────────────┐
    │  │ infrastructure module │  (JPA Persistence, Redis, External Technical Adapters)
    │  └───────────┬───────────┘
    │              │ implements TicketDetailRepository
    ▼              ▼
┌───────────────────┐
│   domain module   │  (Core Entities, Repository Interfaces, Business Rules)
└───────────────────┘
```

### Architectural Characteristics of This Design
1. **Single-Entry Transitive Wiring:** `start` depends solely on `controller`. Through Maven/Gradle transitive dependencies (`start -> controller -> application -> infrastructure -> domain`), all five modules are automatically packaged together at runtime.
2. **Pragmatic Application Layer:** Because `application` depends on both `domain` and `infrastructure`, use-case orchestrators (`TicketDetailAppServiceImpl` and `TicketDetailCacheService`) can coordinate domain logic while directly leveraging infrastructure utilities (such as Redis caching, distributed locks, or event publishers).
3. **Protected Domain Core:** `domain` has **zero outgoing dependencies**. Neither HTTP frameworks (`controller`) nor database libraries (`infrastructure`) can leak into core business entities or domain services.

---

## 2. End-to-End Request Flow (`GET /ticket-details/{id}`)

1. **`controller`**: `TicketDetailController` receives the HTTP request, delegates to `TicketDetailAppService`, and wraps the response in `ResultMessage<T>`.
2. **`application`**: `TicketDetailAppServiceImpl` calls `TicketDetailCacheService` to check the cache, then uses `TicketDetailMapper` to convert the returned `TicketDetail` entity into `TicketDetailDTO`.
3. **`domain`**: On a cache miss, `TicketDetailCacheService` invokes `TicketDetailDomainServiceImpl`, which executes domain logic via the `TicketDetailRepository` interface.
4. **`infrastructure`**: `TicketDetailRepositoryImpl` (injected at runtime via Spring) queries MySQL through `TicketDetailJPAMapper` and returns the `TicketDetail` entity back up the chain.

---

## 3. Module-by-Module Breakdown

### 3.1 `start` Module (Bootstrap & Assembly)
The runnable entry point of the application. Contains no business logic; responsible only for launching Spring Boot and loading environment configurations.
* **Direct Dependency:** `controller` (pulls in `application`, `infrastructure`, and `domain` transitively).
* **Packages & Files:**
  * `com.ddd.start.StartApplication`: Annotated with `@SpringBootApplication(scanBasePackages = "com.ddd")`, `@EnableJpaRepositories(basePackages = "com.ddd")`, and `@EntityScan(basePackages = "com.ddd")`.
  * `src/main/resources/application.yml`: Configures server ports, MySQL datasource connections, JPA/Hibernate settings, and Redis/monitoring endpoints.

---

### 3.2 `controller` Module (Interface / Web Layer)
Acts as the HTTP/REST adapter that translates external client requests into application service calls and formats outgoing JSON responses.
* **Direct Dependency:** `application`.
* **Packages & Files:**
  * `http` (`TicketDetailController`): Exposes REST endpoints (`@RestController`), validates incoming request parameters, and delegates execution to `TicketDetailAppService`.
  * `model.vo` (`ResultMessage<T>`): The standard View Object response envelope (`success`, `code`, `message`, `timestamp`, `result`) returned to frontend clients.
  * `model.enums` (`ResultCode`, `ResultUtil`): Centralized status codes and static helper methods (`ResultUtil.success(...)`, `ResultUtil.error(...)`) to build `ResultMessage` responses consistently.

---

### 3.3 `application` Module (Use Case & Orchestration Layer)
Coordinates application workflows, caching strategies, and data transformations. Remains completely **protocol-agnostic** (knows nothing about HTTP or `ResultMessage`).
* **Direct Dependencies:** `domain`, `infrastructure`.
* **Packages & Files:**
  * `model` (`TicketDetailDTO`): Data Transfer Object used to carry ticket data safely out of the application layer without exposing raw domain entities.
  * `mapper` (`TicketDetailMapper`): Converts between `TicketDetail` (Domain Entity) and `TicketDetailDTO`.
  * `service` (`TicketDetailAppService`): Interface defining the application use cases available to external adapters.
  * `service.impl` (`TicketDetailAppServiceImpl`): Implements use cases by orchestrating cache services, domain services, and DTO mappers.
  * `service.cache` (`TicketDetailCacheService`): Manages read-through/write-through caching before falling back to `TicketDetailDomainService`.

---

### 3.4 `domain` Module (Core Business Layer)
The core of the system. Contains pure business entities, business rules, and repository contracts, completely isolated from external frameworks and databases.
* **Direct Dependencies:** **None**.
* **Packages & Files:**
  * `model.entity` (`TicketDetail`): Core domain entity representing a ticket detail and encapsulating its intrinsic business state and rules.
  * `repository` (`TicketDetailRepository`): Pure Java interface defining *what* persistence operations the domain requires (e.g., `Optional<TicketDetail> findById(Long id)`), without specifying *how* they are executed.
  * `service` (`TicketDetailDomainService`): Interface defining core domain operations that operate on domain entities.
  * `service.impl` (`TicketDetailDomainServiceImpl`): Implements pure domain business logic and interacts with data exclusively through `TicketDetailRepository`.

---

### 3.5 `infrastructure` Module (Persistence & Technical Adapters)
Provides concrete technical implementations for the repository contracts defined in `domain` and houses database/technical integrations.
* **Direct Dependency:** `domain`.
* **Packages & Files:**
  * `persistence.mapper` (`TicketDetailJPAMapper`): Spring Data JPA interface (`extends JpaRepository<TicketDetail, Long>`) that executes SQL queries against MySQL.
  * `repository` (`TicketDetailRepositoryImpl`): Annotated with `@Repository`. Implements `com.ddd.domain.repository.TicketDetailRepository` by delegating database operations to `TicketDetailJPAMapper`.

---

## 4. Architectural FAQ: Why is `TicketDetailRepositoryImpl` in `infrastructure` instead of `domain`?

| Class | Interface Location | Implementation Location | Why? |
| :--- | :--- | :--- | :--- |
| **`TicketDetailAppService`** | `application` | `application` (`service.impl`) | Both the contract and the use-case orchestration belong to the Application layer. |
| **`TicketDetailDomainService`** | `domain` | `domain` (`service.impl`) | Both the contract and the pure business rules belong to the Domain layer. |
| **`TicketDetailRepository`** | `domain` | **`infrastructure`** (`repository`) | **Dependency Inversion Principle (DIP):** The *contract* belongs to the Domain, while the *database technology* belongs to Infrastructure. |

1. **Technology Isolation:** `TicketDetailDomainServiceImpl` contains pure business rules, so it belongs inside `domain`. In contrast, `TicketDetailRepositoryImpl` depends on JPA, Hibernate, and MySQL drivers. Placing it inside `domain` would force `domain` to depend on `infrastructure`, creating a circular dependency (`domain <-> infrastructure`).
2. **Avoiding Circular Dependencies:** Because `infrastructure -> domain` already exists, keeping `TicketDetailRepositoryImpl` inside `infrastructure` preserves a clean, acyclic dependency graph (`application -> infrastructure -> domain`).
3. **Swappable Persistence:** If you later switch from Spring Data JPA to MyBatis, change databases, or alter query mechanics, you only update `TicketDetailRepositoryImpl` inside `infrastructure`—leaving `domain` and `application` untouched.
