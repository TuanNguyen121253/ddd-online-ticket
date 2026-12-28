# AGENTS.md — AI Coding Agent Rules & Project Conventions

> **System Directive for AI Agents:**
> This file is the authoritative, self-contained instruction set and architectural reference for AI coding assistants working in `ddd-online-ticket` (both IDE agents and web chatbot sessions). This file lives at `agents/AGENTS.md`. You must strictly follow every rule below. **Do not hallucinate, infer, or assume missing context.**

---

## 0. Project Identity & Anti-Assumption Protocol (MANDATORY)

### Project Purpose & Learning Context
* **Goal:** `ddd-online-ticket` is a hands-on engineering learning project focused on **senior-level Java system design: building high-concurrency, distributed, and high-performance systems** using **Java 21**, **Spring Boot 3.3.5**, **Pragmatic Domain-Driven Design (DDD)**, **MySQL**, **Redis**, **Redisson**, **Guava**, **Resilience4j**, **Prometheus/Grafana**, and **ELK Stack**.
* **Development Workflow:** Features and tech stacks are introduced incrementally following a video lecture curriculum and validated empirically via **Vegeta** load tests and runtime telemetry (`RuntimePoolMonitor` + `TicketCacheMetrics`).

### Mandatory Guardrails
1. **Never Assume Missing Context:** If a requirement, lecture-specific pattern, business rule, schema column, API contract, error code, or configuration value is not explicitly defined in the prompt or existing repository files, **STOP and ask the user** before writing code.
2. **Respect `Implemented` vs. `Suggested / Lecture-Driven` Boundaries:** Do not preemptively implement unrequested features (e.g., Kafka/RabbitMQ, Redis Pub/Sub invalidation, Bloom Filters, or booking/order flows) unless explicitly requested by the user.
3. **Verify Before Modifying:** Do not guess file paths, class signatures, or YAML keys. Inspect the target file first or ask the user if the file does not exist.
4. **Flag Configuration Discrepancies:** If `application.yml` conflicts with documentation, ask the user which value is authoritative before tuning performance or infrastructure settings.
5. **No Unrequested Content or Artifacts (Strict Output Hygiene):** Never insert internal citation markers, metadata tags, extra sections, or unrequested edits into generated code or Markdown files. Only perform the exact changes requested by the user, and **always ask for explicit confirmation** before adding any extra section, rule, or modification not asked for.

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
* **Server, Virtual Threads & Tomcat (`ddd-start/src/main/resources/application.yml`):**
  * **Port:** `1122`
  * **Java 21 Virtual Threads:** `spring.threads.virtual.enabled: true` (replaces Tomcat's platform `ThreadPoolExecutor` with `VirtualThreadExecutor`)
  * **Tomcat Settings:**
    * `server.tomcat.threads.max: 200` *(configured as fallback/baseline; bypassed when virtual threads are enabled)*
    * `server.tomcat.threads.min-spare: 50`
    * `server.tomcat.accept-count: 2000` *(TCP backlog queue when `max-connections` is full; default `100`)*
    * `server.tomcat.max-connections: 8192` *(default standalone ceiling, currently commented out in `application.yml`)*
    * `server.tomcat.mbeanregistry.enabled: true` *(exposes Tomcat metrics to Spring Boot Actuator & Prometheus)*
  * **Logging (`ddd-start/src/main/resources/logback-spring.xml`):**
    * Ships `INFO+` logs asynchronously via `LogstashTcpSocketAppender` (`LOG_STASH`) to `localhost:5044` as JSON (`mv_date`, `mv_ip`, `mv_thread`, `mv_traceId`, `mv_level`, `mv_logger`, `mv_message`) and prints pipe-delimited logs to `CONSOLE`.
    * Local file logging (`logging.file.name: app.log` in `application.yml`) is toggled on only when needed for offline `grep` analysis and deleted via IntelliJ when finished; do not assume `app.log` is always active.
* **Key Dependencies:**
  * `spring-boot-starter-web`
  * `spring-boot-starter-aop` *(required for Resilience4j annotations to intercept calls via proxies; never remove)*
  * `resilience4j-spring-boot3` (`2.3.0` — `@RateLimiter`, `@CircuitBreaker`)
  * `spring-boot-starter-actuator` + `micrometer-registry-prometheus` *(exposes `/actuator/*`, `/actuator/health`, `/actuator/prometheus`)*
  * `logstash-logback-encoder` *(declared in `ddd-start/pom.xml` for JSON TCP shipping to Logstash)*
  * `com.google.guava:guava` *(declared in `ddd-application/pom.xml` for in-process L1 `Cache<Long, TicketDetail>`)*
  * `lombok` *(compile-time annotation processor configured in root `pom.xml`)*
* **Data & Middleware (`environment/docker-compose-dev.yml`):**
  * **MySQL 8.0 (`pre-event-mysql`):** `jdbc:mysql://localhost:3316/vetautet` (`spring.jpa.hibernate.ddl-auto: none` — never change to `update` or `create`)
  * **Redis 8.12.1 (`pre-event-redis`):** `127.0.0.1:6319` (`Spring Data Redis` + `Redisson 3.17.1`)
  * **Observability (Metrics):** Prometheus `v3.16.0` (`:9090`), Grafana `13.3.2` (`:3000`), Node Exporter (`:9100`), `mysqld_exporter` (`:9104`), `redis_exporter` (`:9121`)
  * **Centralized Logging (ELK `7.17.25`):** Elasticsearch `pre-event-elasticsearch` (`:9200`, `:9300`), Logstash `pre-event-logstash` (`:5044` TCP JSON ➔ `pre-ticket-YYYY.MM.DD`), Kibana `pre-event-kibana` (`:5601`)

---

## 2. Software Design: 5-Module DDD Architecture & Codebase Map

The repository enforces a **5-Module Pragmatic Layered DDD** structure. Compile-time dependencies flow strictly downward:

```text
ddd-start ──► ddd-controller ──► ddd-application ──► ddd-infrastructure ──► ddd-domain
                                        └───────────────────────────────────────▲
```

### 2.1 Module Responsibilities & Key Classes
* **`ddd-start` (Bootstrap & Telemetry):**
  * `com.ddd.StartApplication`: Annotated with `@EnableScheduling`, `@SpringBootApplication(scanBasePackages = "com.ddd")`, `@EnableJpaRepositories(basePackages = "com.ddd")`, `@EntityScan(basePackages = "com.ddd")`.
  * `com.ddd.config.RuntimePoolMonitor`: Logs startup limits (`[Config-*]`) for Tomcat, Jackson, HikariCP, JPA, Redis/Redisson, Resilience4j, and JVM/OS file descriptors; samples peak metrics every `100ms` and prints 1-second delta `[Live]` and `[Alert]` lines during active traffic.
  * `src/main/resources/logback-spring.xml`: Routes `INFO+` logs to `CONSOLE` and async TCP JSON (`LOG_STASH` to `localhost:5044` with `mv_*` schema for Logstash/Elasticsearch).
  * Must **only** declare direct bootstrap/observability dependencies (`ddd-controller`, `micrometer-registry-prometheus`, `logstash-logback-encoder`), pulling remaining modules transitively. Contains zero business logic.
* **`ddd-controller` (HTTP / REST Adapter):**
  * `http/TicketDetailController`: Exposes 4 ticket detail benchmark endpoints + ping (see Section 3.1). Note: `ticketId` is accepted in the route path but currently ignored (queries look up `detailId`).
  * `exception/TicketExceptionHandler`: Annotated with `@RestControllerAdvice`; maps `TicketBusyException` to **HTTP `503 Service Unavailable`** so Vegeta counts lock timeouts as failures.
  * `model/vo/ResultMessage<T>`, `model/enums/ResultCode`, `model/enums/ResultUtil`: Standard JSON response envelope. Never leak Domain Entities (`TicketDetail`) directly in HTTP responses.
* **`ddd-application` (Use Cases, Multi-Level Cache & Metrics):**
  * `service/ticket/TicketDetailAppService` & `impl/TicketDetailAppServiceImpl`: Protocol-agnostic use-case orchestration (no `jakarta.servlet`, HTTP status codes, or `ResultMessage<T>` imports).
  * `service/cache/TicketDetailCacheService`: Orchestrates all 4 read strategies (`no-cache`, `l2-cache`, `distributed-lock-l2-cache`, `l1-l2-cache`).
  * `service/cache/TicketCacheMetrics`: Records Micrometer counters/timers and Guava `CacheStats`, printing `[Cache] flow=...` telemetry every second.
  * `exception/TicketBusyException`: Runtime exception thrown when Redisson `tryLock` times out and Redis L2 is still empty.
  * `mapper/TicketDetailMapper`, `model/TicketDetailDTO`: Entity-to-DTO conversion.
* **`ddd-domain` (Core Entities & Contracts):**
  * `model/entity/TicketDetail`: Core domain entity (currently holds JPA mapping annotations; business rules not yet added).
  * `repository/TicketDetailRepository`: Persistence interface (`findById`).
  * `service/TicketDetailDomainService` & `impl/TicketDetailDomainServiceImpl`: Delegates to `TicketDetailRepository` and returns `null` if not found.
* **`ddd-infrastructure` (Technical Adapters):**
  * `persistence/repository/TicketDetailRepositoryImpl` & `persistence/mapper/TicketDetailJPAMapper`: MySQL JPA persistence adapter.
  * `cache/redis/RedisInfrasService` & `impl/RedisInfrasServiceImpl`: Wraps `RedisTemplate<Object, Object>` (`setObject`, `getObject`).
  * `config/RedisConfig`: Configures `StringRedisSerializer` for keys and `Jackson2JsonRedisSerializer` (with `JavaTimeModule`) for values. Never fall back to JDK serialization.
  * `distributed/redisson/RedisDistributedService`, `RedisDistributedLocker` & `impl/RedisDistributedLockerImpl`: Wraps Redisson `RLock` (`tryLock` with fixed lease and `tryLockWatchdog`).
  * `distributed/redisson/config/RedissonConfig`: Creates singleton `RedissonClient`.

### 2.2 Known Open Layering Violations (Current Code Reality)
AI agents must be aware of these documented technical debts (`docs/01-software-design/domain-dependency-problem.md` & `ARCHITECTURE.md`):
1. `ddd-domain` currently declares `spring-boot-starter-data-jpa`, uses `@Service`, and inherits web dependencies from the root `pom.xml`. **Do not add any new framework dependencies to `ddd-domain`.**
2. `TicketDetail` domain entity is serialized directly into Redis L2 and stored in Guava L1 (shared across request threads—**never mutate cached `TicketDetail` instances in place**).
3. `RedisDistributedLockerImpl` and `TicketDetailRepositoryImpl` currently use `@Service` instead of `@Component` and `@Repository` (new infrastructure adapters should use `@Component` / `@Repository`).
4. `commons-pool2` is not in the dependency tree, so Lettuce uses a single shared multiplexed connection (`shareNativeConnection=true`) rather than a connection pool.

---

## 3. System Design: Caching Flows, Middleware Limits & Measured Baselines

### 3.1 Active Endpoints & Multi-Level Cache Architecture (`v1.2.0`)
1. `GET /ticket/no-cache/{ticketId}/detail/{detailId}` — Direct MySQL read baseline.
2. `GET /ticket/l2-cache/{ticketId}/detail/{detailId}` — Unlocked Redis L2 cache-aside (`PRO_TICKET:ITEM:{id}`, stored without TTL).
3. `GET /ticket/distributed-lock-l2-cache/{ticketId}/detail/{detailId}` — Redis L2 cache-aside guarded by Redisson double-checked locking (`PRO_LOCK_KEY_ITEM{id}`, `tryLock(1, 5, TimeUnit.SECONDS)`), throwing `TicketBusyException` (HTTP `503`) on lock timeout.
4. `GET /ticket/l1-l2-cache/{ticketId}/detail/{detailId}` — **Multi-level L1 Guava + L2 Redis + Redisson Lock flow**:
   ```text
   Guava L1 (in-memory) ── hit ──► return (zero Redis/lock/DB overhead)
      │ miss
      ▼
   Redis L2 ("PRO_TICKET:ITEM:{id}") ── hit ──► put Guava L1 ──► return
      │ miss
      ▼
   Redisson tryLock("PRO_LOCK_KEY_ITEM{id}", wait 1s, lease 5s)
      ├─ acquired ─► double-check Redis L2 ──► if miss: read MySQL ─► SET Redis ─► put Guava L1 ─► return
      └─ timed out ─► re-check Redis L2 ──► if still empty: throw TicketBusyException (HTTP 503)
   ```

### 3.2 Cache & Concurrency Rules
* **Guava L1 Config:** `initialCapacity(10)`, `maximumSize(1000)`, `concurrencyLevel(12)`, `expireAfterWrite(10, TimeUnit.MINUTES)`, `recordStats()`.
* **Staleness & Stock Safety Rule:** Because Guava L1 is local to each JVM instance with a 10-minute write TTL and no cross-instance invalidation yet, **never decide a ticket sale or deduct inventory from L1 cache**.
* **Virtual Thread Pinning Rule:** Because `spring.threads.virtual.enabled: true` is active, **never use `synchronized` blocks** around blocking Redis, Redisson, or JDBC calls—always use Redisson `RLock` or `ReentrantLock` to avoid pinning carrier threads.
* **Middleware Capacity Mismatch:** Redis standalone `maxclients` is `10,000`, whereas MySQL `max_connections` is `151` (`HikariCP` max pool is `100`). Cache-miss storms must always be absorbed before reaching MySQL.

### 3.3 Measured Capacity Baselines (12-CPU Single Host)
* **Uncached MySQL (`/no-cache`):** `~2,000 RPS` max sustained (collapsed at `4,000 RPS`).
* **`v1.0.0` (Unlocked Redis L2, `200` platform threads):** `10,000–12,000 RPS` sustained (`0.62 ms` `p50`); collapsed at `18,000 RPS` (`8,192` `maxConnections` saturated).
* **`v1.1.0` (Locked Redis L2, `10` platform threads):** `10,000 RPS` sustained (`0.75 ms` `p50`); collapsed at `15,000 RPS` (`maxThreads=10` queue starvation).
* **`v1.2.0` (Guava L1 + Locked Redis L2 + Virtual Threads):** **`20,000 RPS` sustained with 100% HTTP `200` (`0.73 ms` `p50`, `102–114 ms` `p99`)** and **`24,560 RPS` peak (`100%` success)**, bounded by single-host CPU (`99–100%`) and Vegeta's `MAX_CONNS=2000` cap (`docs/05-performance-testing/benchmarks/v1.2-ticket-detail-l1-l2-cache.md`).

---

## 4. Build, Run & Verification Commands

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
* **Run Vegeta Load Tests (`performance-tests/claude-vegeta-load-test.sh`):**
  * Use `LIVE=0` for `RATES >= 9000` (`LIVE=1` only for `RATES <= 8000`).
  * **Vegeta `v12.13.0` CLI Warning:** Do **not** pass `-max-workers` (unsupported in `v12.13.0`); use `VEGETA_CPUS`, `WORKERS`, and `MAX_CONNS`:
    ```bash
    LIVE=0 VEGETA_CPUS=12 WORKERS=12 MAX_CONNS=2000 \
    RATES="15000 20000 25000" RUNS=3 DURATION=120s \
    URL=http://localhost:1122/ticket/l1-l2-cache/1/detail/1 \
    ./performance-tests/claude-vegeta-load-test.sh
    ```
  * *High-RPS Tip:* Before extreme RPS benchmarks, set `spring.jpa.show-sql: false` and `spring.jackson.serialization.indent-output: false` in `application.yml` to minimize I/O and serialization overhead.
* **Verify Actuator, Tomcat, Prometheus & ELK Endpoints:**
  * Health: `curl -s http://localhost:1122/actuator/health | jq`
  * Tomcat Metrics: `curl -s http://localhost:1122/actuator/prometheus | grep tomcat_threads`
  * Circuit Breakers: `curl -s http://localhost:1122/actuator/circuitbreakers | jq`
  * Elasticsearch Health & Indices: `curl -s http://localhost:9200/_cluster/health | jq` and `curl -s "http://localhost:9200/_cat/indices?v"`

---

## 5. Suggested Next Learning Areas (Lecture-Driven Options)

*(Note: These are optional architectural progressions for upcoming video lectures—never implement any item below unless explicitly requested by the user.)*

1. **Cold-Cache Stampede & Backpressure Testing:** Run Vegeta against a freshly deleted Redis key (`DEL PRO_TICKET:ITEM:1` in `pre-event-redis` with warmup skipped) to observe `TicketDetailCacheService` lock contention, `dbGet` single-flight behavior, and HTTP `503` (`TicketBusyException`) responses under miss storms.
2. **Cache Avalanche & Cache Penetration Protection:** Add L2 Redis TTL + random jitter (`3600s + 0–300s`) and short-TTL (`30–60s`) null sentinel caching (or a Redisson Bloom Filter) in `TicketDetailCacheService` (`loadAndCache` TODOs) so missing ticket IDs do not bypass caches to MySQL.
3. **Cross-Instance L1 Cache Invalidation:** Introduce Redis Pub/Sub event broadcasting so multiple `ddd-online-ticket` instances evict stale Guava L1 entries immediately when ticket data changes.
4. **Resilience4j Protection on Ticket Endpoints:** Apply tuned `@RateLimiter` and `@CircuitBreaker` policies to `TicketDetailController` to test graceful traffic shedding during flash-sale spikes.
5. **High-Concurrency Flash-Sale Ordering & Inventory Deduction:** Build the ticket reservation/order write path without overselling (e.g., atomic Redis Lua stock decrement, distributed lock, or MySQL optimistic locking) paired with asynchronous order persistence via Kafka or RabbitMQ.
6. **Domain Isolation & Automated Testing:** Decouple JPA/Spring annotations from `ddd-domain` (`docs/01-software-design/domain-dependency-problem.md`) and add unit/integration test suites.

---

## 6. Commit & Documentation Synchronization Rules (MANDATORY)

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
  * Docker Compose / Prometheus / Grafana / ELK / OS permissions ➔ `docs/04-devops-observability/`
  * Load test methodology & benchmark reports ➔ `docs/05-performance-testing/`
  * Developer setup / Git commit & tag rules ➔ `docs/06-team-guidelines/`
  * Troubleshooting symptoms & fixes ➔ `docs/07-runbooks/`
  * Outages & collapsed load test postmortems ➔ `docs/08-incidents/`
* **Master Index Sync:** Whenever a new file is added to `docs/` or a draft/planned doc becomes implemented, update `docs/README.md` (Sections 5 & 6).
