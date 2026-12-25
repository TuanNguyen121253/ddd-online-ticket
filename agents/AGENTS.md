# AGENTS.md — AI Coding Agent Rules & Project Conventions

> **System Directive for AI Agents:**
> This file is the authoritative instruction set for AI coding assistants working in `ddd-online-ticket`. This file is in agents/AGENTS.md. You must strictly follow every rule below. **Do not hallucinate, infer, or assume missing context.**


---

## 0. Anti-Assumption & Clarification Protocol (MANDATORY)

1. **Never Assume Missing Context:** If a requirement, business rule, schema column, API contract, error code, or configuration value is not explicitly defined in the prompt or existing repository files, **STOP and ask the user** before writing code.
2. **Respect `planned` vs. `implemented` Boundaries:** Refer to `docs/README.md` (Section 5) before building features. Items marked **`planned`** (e.g., L1 Caffeine/Guava cache, Redis Pub/Sub invalidation, Redisson Bloom Filter, Business rules, Data model, API contract) must not be implemented unless explicitly requested by the user.
3. **Verify Before Modifying:** Do not guess file paths, class signatures, or YAML keys. Inspect the target file first or ask the user if the file does not exist.
4. **Flag Configuration Discrepancies:** If `application.yml` conflicts with documentation (for example, `server.tomcat.threads.max: 10` and `hikari.maximum-pool-size: 100` in `ddd-start/src/main/resources/application.yml` vs. `200` Tomcat threads and `20` HikariCP max in `docs/02-system-design/caching-and-concurrency-design.md`), ask the user which value is authoritative before tuning performance or infrastructure settings.

---

## 1. Tech Stack & Runtime Environment

* **Language:** Java `21` (`maven.compiler.release=21`)
* **Framework:** Spring Boot `3.3.5`
* **Build Tool:** Maven (Multi-module POM: `com.ddd:ddd-online-ticket:1.0-SNAPSHOT`)
* **Key Dependencies:**
  * `spring-boot-starter-web` (Application port: `1122`, Tomcat max threads: `10` in dev `application.yml`)
  * `spring-boot-starter-aop` (Required for Resilience4j annotations `@RateLimiter` and `@CircuitBreaker` to intercept calls via proxies; never remove)
  * `resilience4j-spring-boot3` (`2.3.0` — instances: `backendA`, `backendB`, `checkRandom`)
  * `spring-boot-starter-actuator` (Exposes `/actuator/*`, `/actuator/health`, `/actuator/circuitbreakers`, `/actuator/prometheus`)
  * `lombok` (Compile-time annotation processor configured in root `pom.xml`)
* **Data & Middleware (`environment/docker-compose-dev.yml`):**
  * **MySQL 8.0 (`pre-event-mysql`):** Host `localhost:3316` -> Container `3306`, database `vetautet` (`spring.jpa.hibernate.ddl-auto: none` — never change to `update` or `create`; schema initialized via `environment/mysql/init/ticket_init.sql`)
  * **Redis 8.12.1 (`pre-event-redis`):** Host `127.0.0.1:6319` -> Container `6379` (`Spring Data Redis` + `Redisson`)
  * **Observability Stack:**
    * Prometheus `v3.16.0` (`pre-event-prometheus` on `:9090`)
    * Grafana `13.3.2` (`pre-event-grafana` on `:3000`)
    * Node Exporter `v1.13.1` (`pre-event-node-exporter` on `:9100`)
    * MySQL Exporter `v0.21.0` (`pre-event-mysqld-exporter` on `:9104`)
    * Redis Exporter `v1.100.0` (`pre-event-redis-exporter` on `:9121`)

---

## 2. DDD Architecture & Module Invariants

The repository enforces a **5-Module Pragmatic Layered DDD** structure. Compile-time dependencies flow strictly downward:

```text
ddd-start ──► ddd-controller ──► ddd-application ──► ddd-infrastructure ──► ddd-domain
```

### Module Boundaries & Rules
* **`ddd-start`**: Bootstrap entry point (`com.ddd.start.StartApplication`) and `application.yml`. Must **only** declare a direct dependency on `ddd-controller` (relying on transitive wiring for the remaining modules). Contains zero business logic.
* **`ddd-controller`**: HTTP/REST adapters (`@RestController` in `http`, e.g., `TicketDetailController`), View Objects (`ResultMessage<T>` in `model.vo`), and response helpers (`ResultCode`, `ResultUtil` in `model.enums`). Depends only on `ddd-application`. Never leak Domain Entities (`TicketDetail`) directly in HTTP responses.
* **`ddd-application`**: Use-case orchestration (`*AppService`, `*AppServiceImpl`), L2 cache orchestration (`TicketDetailCacheService`), DTOs (`TicketDetailDTO`), and Entity-to-DTO mappers (`TicketDetailMapper`). Must remain **protocol-agnostic** (no `jakarta.servlet`, HTTP status codes, or `ResultMessage<T>` imports).
* **`ddd-domain`**: Pure core entities (`TicketDetail`), repository interfaces (`TicketDetailRepository`), and domain services (`*DomainService`, `*DomainServiceImpl`). **MUST have ZERO outgoing dependencies** on Spring Web, JPA/Hibernate, Redis, Redisson, or `ddd-infrastructure`.
* **`ddd-infrastructure`**: Implements `ddd-domain` repository contracts (`TicketDetailRepositoryImpl` delegating to `TicketDetailJPAMapper`) and wraps Redis/Redisson (`RedisConfig`, `RedissonConfig`, `RedisInfrasServiceImpl`, `RedisDistributedLockerImpl`).

### Spring Stereotype & Serialization Conventions
* **`@Service`**: Use **strictly** in `ddd-domain` and `ddd-application` for classes holding business logic or use-case/cache orchestration (`TicketDetailDomainServiceImpl`, `TicketDetailAppServiceImpl`, `TicketDetailCacheService`).
* **`@Component`**: Use in `ddd-infrastructure` for technical adapters (`RedisInfrasServiceImpl`, `RedisDistributedLockerImpl`).
* **`@Repository`**: Use in `ddd-infrastructure` for persistence implementations (`TicketDetailRepositoryImpl`).
* **Redis Serialization**: Always use `StringRedisSerializer` for keys and `Jackson2JsonRedisSerializer` (configured with `JavaTimeModule`) for values. Never fall back to default JDK serialization.
* **Cache Key Format**: Follow `PRO_TICKET:ITEM:{id}` for ticket detail L2 cache keys.

---

## 3. Build, Run, Infrastructure & Load Testing Commands

### Maven Build & Spring Boot Run
```bash
# Compile & package all 5 modules
mvn clean package -DskipTests

# Run all unit/integration tests
mvn test

# Run Spring Boot application (port 1122)
mvn -pl ddd-start spring-boot:run
```

### Docker Compose Infrastructure (`environment/docker-compose-dev.yml`)
```bash
# Start MySQL, Redis, Prometheus, Grafana, and Exporters
docker compose -f environment/docker-compose-dev.yml up -d

# Stop local infrastructure containers
docker compose -f environment/docker-compose-dev.yml down
```
* **Docker Bind-Mount Rule:** Config files in `docker-compose-dev.yml` use `create_host_path: false` so Docker fails fast instead of creating empty directories. Ensure `./mysql/init`, `./prometheus/prometheus.yml`, and `./mysqld-exporter/.my.cnf` exist inside `environment/` before starting.
* **Prometheus Permissions on Linux:** `pre-event-prometheus` runs with `user: "${UID:-1000}:${GID:-1000}"` to prevent `nobody` (UID `65534`) write errors on `./data/prometheus_data`.

### Actuator Verification Endpoints
* **Health & CircuitBreakers:** `curl http://localhost:1122/actuator/health`
* **CircuitBreaker States:** `curl http://localhost:1122/actuator/circuitbreakers`
* **Prometheus Metrics:** `curl http://localhost:1122/actuator/prometheus`

### Vegeta Load Testing (`performance-tests/claude-vegeta-load-test.sh`)
* **Prerequisites:** `vegeta` (`v12.13.0`) and `jq` installed; `jaggr` and `jplot` required only when `LIVE=1`.
* **Safe Execution Rules:**
  * Use `LIVE=1` **only** when `RATES <= 8000`.
  * Always use `LIVE=0` (default) when `RATES >= 9000` to prevent Kitty/CPU overload (`Node Exporter` sys load > 200%).
  * Results are written automatically to `performance-tests/reports/<YYYYMMDD-HHMMSS>/summary.csv`.
```bash
# Default direct MySQL baseline (500 1000 1500 2000 RPS)
./performance-tests/claude-vegeta-load-test.sh

# Redis L2 cache high-throughput benchmark (LIVE=0 mandatory at 10k+ RPS)
LIVE=0 RATES="5000 8000 10000 12000" RUNS=4 DURATION=120s URL=http://localhost:1122/ticket/l2-cache/1/detail/1 ./performance-tests/claude-vegeta-load-test.sh
```

---

## 4. Commit, Tagging & Documentation Synchronization Rules (MANDATORY)

Every time you propose, generate, or apply code, infrastructure, or documentation changes, you **MUST** conclude your response with:
1. **A Commit Message** following `docs/06-team-guidelines/git-commit-guidelines.md`.
2. **A Documentation Impact Checklist** listing exact files in `docs/` that need updates according to `docs/README.md`.

### Commit Message Rules (Conventional Commits v1.0.0 + 50/72 Rule)
* **Header:** `<type>(<scope>)[!]: <description>` — imperative present tense, lowercase start, no trailing period, under **50 characters** (hard cap 72).
* **Allowed Types:** `feat`, `fix`, `refactor`, `perf`, `test`, `docs`, `build`, `style`, `ci`, `chore`, `ops`, `revert`.
  * Use **`ops(<scope>):`** for observability stacks (Prometheus, Grafana, exporters, ELK), Redis/MySQL clustering, and production runtime operations.
  * Use **`chore(infra):`** for local developer Docker setup (`environment/docker-compose-dev.yml`) and `.gitignore` maintenance.
* **Allowed Scopes:**
  * *DDD Modules:* `ddd-start`, `ddd-controller`, `ddd-application`, `ddd-domain`, `ddd-infrastructure`
  * *Functional Areas:* `ticket`, `order`, `auth`, `cache`, `lock`
  * *Infra & Docs:* `infra`, `observability`, `docker`, `architecture`, `guides`, `root`
* **Body & Footers:** Separate from header with one blank line; wrap at **72 characters** using `- ` bullets explaining **what** and **why**. Never mix unrelated concerns (`docs` or `chore` inside a `feat` commit).

### Release Tagging Rules (`docs/06-team-guidelines/git-tagging-guidelines.md`)
* Never create or suggest tags on broken or unbenchmarked code.
* Always use **annotated tags** (`git tag -a v<MAJOR>.<MINOR>.<PATCH>[-<milestone-label>] -m "..."`) documenting both achieved metrics/features and the next planned iteration.

### Documentation Routing & Master Index Sync (`docs/README.md`)
* **Single Source of Truth:** Never duplicate rules across files; link to the canonical file.
* **Where New/Updated Docs Go:**
  * Business rules / SLOs / roadmap ➔ `docs/00-product/`
  * DDD modules / layers (`VO`, `DTO`, `Command`, `Query`, `Entity`) / API contracts ➔ `docs/01-software-design/`
  * Caching, distributed locks, sequence flows, Resilience4j ➔ `docs/02-system-design/`
  * Major technical choices & trade-offs (new ADR file; never rewrite old ADRs) ➔ `docs/03-system-decisions/`
  * Docker Compose / Prometheus / Grafana / Exporters / OS permissions ➔ `docs/04-devops-observability/`
  * Load test methodology, Vegeta/k6 setup, benchmark reports ➔ `docs/05-performance-testing/`
  * Developer setup / Git commit & tagging rules ➔ `docs/06-team-guidelines/`
  * Troubleshooting symptoms & fixes ➔ `docs/07-runbooks/`
  * Outages & collapsed load test postmortems ➔ `docs/08-incidents/`
* **Master Index Update:** Whenever a file is created under `docs/` or transitions from `planned` to `implemented`, update **Section 5 (Master Documentation Index)** of `docs/README.md`.
