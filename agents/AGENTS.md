# AGENTS.md — AI Coding Agent Rules & Project Conventions

> **System Directive for AI Agents:**
> This file is the authoritative instruction set for AI coding assistants working in `ddd-online-ticket`. This file is in `agents/AGENTS.md`. You must strictly follow every rule below. **Do not hallucinate, infer, or assume missing context.**


---

## 0. Anti-Assumption & Clarification Protocol (MANDATORY)

1. **Never Assume Missing Context:** If a requirement, business rule, schema column, API contract, error code, or configuration value is not explicitly defined in the prompt or existing repository files, **STOP and ask the user** before writing code.
2. **Respect `planned` vs. `implemented` Boundaries:** Refer to `docs/README.md` (Section 5) before building features. Items marked **`planned`** (e.g., Redis Pub/Sub cross-instance L1 invalidation, Redisson Bloom Filter, Business rules, Data model, API contract) must not be implemented unless explicitly requested by the user.
3. **Verify Before Modifying:** Do not guess file paths, class signatures, or YAML keys. Inspect the target file first or ask the user if the file does not exist.
4. **Flag Configuration Discrepancies:** If `application.yml` conflicts with documentation, ask the user which value is authoritative before tuning performance or infrastructure settings.

---

## 1. Tech Stack & Runtime Environment

* **Language:** Java `21` (`maven.compiler.release=21`)
* **Framework:** Spring Boot `3.3.5`
* **Build Tool:** Maven (Multi-module POM: `com.ddd:ddd-online-ticket:1.0-SNAPSHOT`)
* **Application Startup (IntelliJ IDEA):**
  * **Run/Debug Configuration Name:** `Java DDD Online Ticket`
  * **Main Class:** `com.ddd.StartApplication`
  * **Classpath / Module:** `-cp ddd-start` (Java 21 SDK)
  * **Working Directory:** Repository root (`.../ddd-online-ticket`)
* **Server, Tomcat & Logging (`ddd-start/src/main/resources/application.yml`):**
  * **Port:** `1122`
  * **Tomcat Max Threads:** `server.tomcat.threads.max: 200`
  * **Tomcat MBean Registry:** `server.tomcat.mbeanregistry.enabled: true` (required to expose `tomcat.threads.*` metrics to Spring Boot Actuator & Prometheus)
  * **File Logging:** `logging.file.name: app.log` (writes `app.log` into the IntelliJ working directory = repository root `ddd-online-ticket/app.log`; must be ignored in `.gitignore`)
* **Key Dependencies:**
  * `spring-boot-starter-web`
  * `spring-boot-starter-aop` (Required for Resilience4j annotations to intercept calls via proxies; never remove)
  * `resilience4j-spring-boot3` (`2.3.0` — `@RateLimiter`, `@CircuitBreaker`)
  * `spring-boot-starter-actuator` (Exposes `/actuator/*`, `/actuator/health`, `/actuator/prometheus`)
  * `com.google.guava:guava` (Declared in `ddd-application/pom.xml` for in-process L1 `Cache<Long, TicketDetail>`)
  * `lombok` (Compile-time annotation processor configured in root `pom.xml`)
* **Data & Middleware (`environment/docker-compose-dev.yml`):**
  * **MySQL 8.0 (`pre-event-mysql`):** `jdbc:mysql://localhost:3316/vetautet` (`spring.jpa.hibernate.ddl-auto: none` — never change to `update` or `create`)
  * **Redis 8.12.1 (`pre-event-redis`):** `127.0.0.1:6319` (`Spring Data Redis` + `Redisson`)
  * **Observability:** Prometheus `v3.16.0` (`:9090`), Grafana `13.3.2` (`:3000`), Node Exporter (`:9100`), `mysqld_exporter` (`:9104`), `redis_exporter` (`:9121`)

---

## 2. DDD Architecture & Module Invariants

The repository enforces a **5-Module Pragmatic Layered DDD** structure. Compile-time dependencies flow strictly downward:

```text
ddd-start ──► ddd-controller ──► ddd-application ──► ddd-infrastructure ──► ddd-domain
```

### Module Boundaries & Rules
* **`ddd-start`**: Bootstrap entry point (`com.ddd.StartApplication`), `RuntimePoolMonitor`, and `application.yml`. Must **only** declare a direct dependency on `ddd-controller` (relying on transitive wiring for the remaining modules). Contains zero business logic.
* **`ddd-controller`**: HTTP/REST adapters (`@RestController` in `http`), exception mappers (`TicketExceptionHandler` mapping `TicketBusyException` to HTTP `503`), View Objects (`ResultMessage<T>` in `model.vo`), and response helpers (`ResultCode`, `ResultUtil` in `model.enums`). Depends only on `ddd-application`. Never leak Domain Entities (`TicketDetail`) directly in HTTP responses.
* **`ddd-application`**: Use-case orchestration (`*AppService`, `*AppServiceImpl`), multi-level cache orchestration (`TicketDetailCacheService` with Guava L1 + Redis L2 + Redisson distributed lock), cache telemetry (`TicketCacheMetrics`), domain-boundary exceptions (`TicketBusyException`), DTOs (`TicketDetailDTO`), and Entity-to-DTO mappers (`TicketDetailMapper`). Must remain **protocol-agnostic** (no `jakarta.servlet`, HTTP status codes, or `ResultMessage<T>` imports).
* **`ddd-domain`**: Pure core entities (`TicketDetail`), repository interfaces (`TicketDetailRepository`), and domain services (`*DomainService`, `*DomainServiceImpl`). **MUST have ZERO outgoing dependencies** on Spring Web, JPA/Hibernate, Redis, Redisson, Guava, or `ddd-infrastructure`. *Current code breaks this rule (JPA starter, `@Service`, inherited web stack); do not add more. See `docs/01-software-design/domain-dependency-problem.md`.*
* **`ddd-infrastructure`**: Implements `ddd-domain` repository contracts (`TicketDetailRepositoryImpl` delegating to `TicketDetailJPAMapper`) and wraps Redis/Redisson (`RedisConfig`, `RedissonConfig`, `RedisInfrasServiceImpl`, `RedisDistributedLockerImpl`).

### Spring Stereotype, Caching & Lock Conventions
* **`@Service`**: Use **strictly** in `ddd-domain` and `ddd-application` for classes holding business logic or use-case/cache orchestration.
* **`@Component`**: Use in `ddd-infrastructure` for technical adapters (`RedisInfrasServiceImpl`). *`RedisDistributedLockerImpl` still uses `@Service`.*
* **`@Repository`**: Use in `ddd-infrastructure` for persistence implementations. *`TicketDetailRepositoryImpl` still uses `@Service`.*
* **Redis Serialization**: Always use `StringRedisSerializer` for keys and `Jackson2JsonRedisSerializer` (configured with `JavaTimeModule`) for values. Never fall back to default JDK serialization.
* **Cache & Lock Key Formats & Rules**:
  * **L1 Guava Cache (`TicketDetailCacheService`):** `initialCapacity(10)`, `maximumSize(1000)`, `concurrencyLevel(12)`, `expireAfterWrite(10, TimeUnit.MINUTES)`, `recordStats()`. Never mutate cached `TicketDetail` instances in place; never decide ticket sales/stock availability from this cache (up to 10-minute staleness).
  * **L2 Redis Cache Key:** `PRO_TICKET:ITEM:{id}`
  * **Redisson Distributed Lock Key:** `PRO_LOCK_KEY_ITEM{id}` (`tryLock(1, 5, TimeUnit.SECONDS)`)

---

## 3. Build, Run & Verification Commands

* **Compile & Package All Modules:**
  ```bash
  mvn clean package -DskipTests
  ```
* **Run All Tests:**
  ```bash
  mvn test
  ```
* **Start Local Infrastructure (`environment/docker-compose-dev.yml`):**
  ```bash
  docker compose -f environment/docker-compose-dev.yml up -d
  ```
* **Start Spring Boot Application:**
  * Run **`Java DDD Online Ticket`** (`com.ddd.StartApplication`, `-cp ddd-start`, working directory = repo root) from **IntelliJ IDEA**.
  * Tail runtime logs from repository root:
    ```bash
    tail -f app.log
    ```
* **Run Vegeta Load Tests (`performance-tests/claude-vegeta-load-test.sh`):**
  * Use `LIVE=0` for `RATES >= 9000` (`LIVE=1` only for `RATES <= 8000`):
    ```bash
    RATES="10000 12000" RUNS=3 DURATION=120s LIVE=0 URL=http://localhost:1122/ticket/l1-l2-cache/1/detail/1 ./performance-tests/claude-vegeta-load-test.sh
    ```
* **Verify Actuator, Tomcat Threads & Resilience4j Endpoints:**
  * Health: `curl -s http://localhost:1122/actuator/health | jq`
  * Tomcat Busy / Max Threads:
    ```bash
    curl -s http://localhost:1122/actuator/metrics/tomcat.threads.busy | jq
    curl -s http://localhost:1122/actuator/metrics/tomcat.threads.config.max | jq
    ```
  * Circuit Breakers: `curl -s http://localhost:1122/actuator/circuitbreakers | jq`
  * Prometheus Metrics: `curl -s http://localhost:1122/actuator/prometheus | grep tomcat_threads`

---

## 4. Commit & Documentation Synchronization Rules (MANDATORY)

Every time you propose, generate, or apply code or configuration changes, you **MUST** conclude your response with:
1. **A Commit Message** following Conventional Commits `v1.0.0` (50-character subject limit, 72-character body wrap, using DDD module scopes such as `root`, `agents`, `ddd-start`, `ddd-controller`, `ddd-application`, `ddd-infrastructure`, `ddd-domain`, `docs`, `chore(infra):`, or `ops:`).
2. **A Documentation Impact Checklist** identifying exact files under `docs/` that must be updated or created according to `docs/README.md` (Sections 2 & 3).

### Documentation Governance Quick-Map
* **Single Source of Truth:** Never duplicate rules across files; link to the canonical document.
* **Folder Routing:**
  * Business rules / SLOs / roadmap ➔ `docs/00-product/`
  * DDD modules / layers (`VO`, `DTO`, `Entity`) / API contracts ➔ `docs/01-software-design/`
  * Caching, locks, Resilience4j flows ➔ `docs/02-system-design/`
  * Architectural choices & trade-offs (new ADR file; never rewrite old ADRs) ➔ `docs/03-system-decisions/`
  * Docker Compose / Prometheus / Grafana / OS permissions ➔ `docs/04-devops-observability/`
  * Load test methodology & benchmark reports ➔ `docs/05-performance-testing/`
  * Developer setup / Git commit & tag rules ➔ `docs/06-team-guidelines/`
  * Troubleshooting symptoms & fixes ➔ `docs/07-runbooks/`
  * Outages & collapsed load test postmortems ➔ `docs/08-incidents/`
* **Master Index Sync:** Whenever a new file is added to `docs/` or a `planned` doc becomes `implemented`, update `docs/README.md` (Section 5).
