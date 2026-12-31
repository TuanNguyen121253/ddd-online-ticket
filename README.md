# Online Ticket System (`ddd-online-ticket`)

This Java 21 and Spring Boot 3.3.5 project explores how a ticketing backend handles many people reading the same ticket at once. It uses five Maven modules to separate HTTP requests, application workflows, domain logic, persistence and startup.

[Documentation index](docs/README.md) · [Load tests](performance-tests/README.md) · [Agent instructions](AGENTS.md) · [Codex workflow](agents/openai/README.md)

## Ticket detail and inventory

`GET /ticket/{ticketId}/detail/{detailId}` looks up the detail by `detailId`.
A client can send the version from an earlier response as `?version=42`.
The service checks the local Guava entry against that version before
reusing it. See [cache consistency](docs/02-system-design/cache/multi-level-cache-consistency.md).

The four benchmark routes below isolate the cost of MySQL, Redis, distributed locking and local caching. On the two locked benchmark paths, a request that times out waiting for the lock and still finds no cached value receives HTTP 503.

The experimental `GET /orders/{ticketId}/{quantity}/level1` route is in development. **Calling it changes inventory.** It returns a boolean from a conditional stock update. A retry can deduct again. See the [API contract and proposed fixes](docs/01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code). Order creation and reservation guarantees remain separate work.

## Measured Benchmark Progression (12-CPU Single Host)

These historical results depend on the host and configuration. Tests ran with **Vegeta (`v12.13.0`)** against `GET /ticket/.../1/detail/1` (`120s` sustained runs):

| Version | Strategy & Runtime | Endpoint | Max Clean Sustained RPS (`p50 < 1 ms`) | Peak Tested RPS (`100%` HTTP 200) | Report |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Baseline** | Direct MySQL (No Cache) | `/ticket/no-cache/...` | `~2,000 RPS` *(collapsed at `4,000`)* | `2,000 RPS` | [v1.0.0 Report](./docs/05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-claude.md) |
| **`v1.0.0`** | Redis L2 Cache-Aside | `/ticket/l2-cache/...` | `10,000 RPS` (`0.62 ms` `p50`) | `12,000 RPS` *(2 of 3 runs passed)* | [v1.0.0 Report](./docs/05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-claude.md) |
| **`v1.1.0`** | Redis L2 + Redisson Lock (`10` vs `200` Tomcat threads) | `/ticket/distributed-lock-l2-cache/...` | `10,000 RPS` (`0.75 ms` `p50`) | `12,000 RPS` *(collapsed at `15k`)* | [v1.1.0 Report](./docs/05-performance-testing/benchmarks/v1.1.0-ticket-detail-distributed-lock-cache-tomcat-benchmark.md) |
| **`v1.2.0`** | **Guava L1 + Locked Redis L2 + Virtual Threads** | `/ticket/l1-l2-cache/...` | **`20,000 RPS` (`0.73 ms` `p50`)** | **`24,560 RPS`** *(single-host CPU bound)* | [v1.2.0 Report](./docs/05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md) |

---

## Multi-Module DDD Architecture

```text
ddd-online-ticket/
├── ddd-start/              # Bootstrap (StartApplication), RuntimePoolMonitor, application.yml, logback-spring.xml
├── ddd-controller/         # HTTP/REST adapters (TicketDetailController), TicketExceptionHandler (503), ResultMessage<T>
├── ddd-application/        # Use cases, TicketDetailCacheService (Guava L1 + Redis L2 + Lock), TicketCacheMetrics, DTOs
├── ddd-domain/             # Core entities (TicketDetail), repository interfaces, and domain services
├── ddd-infrastructure/     # MySQL JPA persistence, RedisTemplate config, Redisson distributed lock adapters
├── environment/            # Docker Compose stack (MySQL, Redis, Prometheus, Grafana, Exporters, ELK)
├── performance-tests/      # Vegeta benchmarks, JMeter lecture plans and optional k6 scripts
├── AGENTS.md               # Repository-wide Codex preflight and project instructions
├── agents/                 # AI coding agent conventions and project guardrails (AGENTS.md)
├── docs/                   # Architecture, system design, observability guides, runbooks, and benchmarks
└── pom.xml                 # Parent Maven BOM & multi-module dependency management
```

### Module Dependency Flow
```text
ddd-start
  └──▶ ddd-controller ──▶ ddd-application ──▶ ddd-domain ◀── ddd-infrastructure
                          └──▶ ddd-infrastructure
```
> **Architectural Note:** `ddd-domain` should remain isolated from outer layers and frameworks. The module arrows point inward today, though `ddd-domain` still carries JPA/Spring dependencies—see [Domain Dependency Problem](./docs/01-software-design/domain-dependency-problem.md).

---

## Tech Stack

* **Core Runtime:** Java 21 (Virtual Threads enabled), Spring Boot 3.3.5, Spring AOP, Apache Maven
* **Data & Caching:** MySQL 8.0 (`HikariCP`), Redis 8.12.1 (`Lettuce` + `Jackson2JsonRedisSerializer`), Guava `Cache` (L1), Redisson 3.17.1 (`RLock`)
* **Fault Tolerance:** Resilience4j 2.3.0 (`RateLimiter`, `CircuitBreaker`)
* **Observability & Logging:** Spring Boot Actuator, Micrometer, Prometheus `v3.16.0`, Grafana `13.3.2`, ELK Stack `7.17.25` (`Elasticsearch`, `Logstash`, `Kibana` + `logstash-logback-encoder`)
* **Load Testing:** Vegeta `v12.13.0` with `jq`, Apache JMeter for stock tests

---

## Getting Started

### Prerequisites
* Java 21+ (managed via [SDKMAN!](https://sdkman.io "SDKMAN official website"))
* Maven 3.9+
* Docker & Docker Compose
* Vegeta `v12.13.0` and `jq` for read benchmarks, or JMeter for stock tests *(optional)*

### 1. Start Backing Services & Observability Stack
```bash
docker compose -f environment/docker-compose-dev.yml up -d
```
* **MySQL:** `localhost:3316` (`vetautet`) · **Redis:** `127.0.0.1:6319`
* **Prometheus:** `http://localhost:9090` · **Grafana:** `http://localhost:3000` (`admin` / `admin`) · **Kibana:** `http://localhost:5601`

### 2. Build & Run the Application
```bash
# Install sibling modules before running ddd-start separately
mvn clean install

# Run the application (starts on port 1122)
mvn -pl ddd-start spring-boot:run
```

### 3. Check the running application

The [MySQL initialization script](environment/mysql/init/ticket_init.sql) seeds a fresh database. From a second terminal, check health and read a seeded ticket.

```bash
curl -fsS http://localhost:1122/actuator/health
curl -fsS http://localhost:1122/ticket/1/detail/1
```

Use the [load testing guide](performance-tests/README.md) for a short Vegeta run or the JMeter stock deduction exercise.

---

## Documentation Hub

Start at the **[Documentation Index (`docs/README.md`)](./docs/README.md)** or jump directly to:
* [System Architecture (`ARCHITECTURE.md`)](./docs/01-software-design/ARCHITECTURE.md)
* [Domain Dependency Problem](./docs/01-software-design/domain-dependency-problem.md)
* [Cache Specification (Guava L1 + Redis L2 + Redisson Lock)](./docs/02-system-design/cache/cache-specification.md)
* [ELK Stack Setup Guide](./docs/04-devops-observability/elk-setup-guide.md) & [Kibana Search Guide](./docs/04-devops-observability/kibana-search-guide.md)
* [v1.2.0 Benchmark Report (15k–25k RPS)](./docs/05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md)
