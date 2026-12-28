# Online Ticket System (`ddd-online-ticket`)

A high-concurrency, distributed backend learning project built with **Java 21**, **Spring Boot 3.3.5**, and **Pragmatic Domain-Driven Design (DDD)**—focusing on multi-level caching, distributed locking, Java 21 Virtual Threads, full-stack observability, and empirical Vegeta load testing (`v1.3.0`).

---

## Core Engineering Pillars & Current Capabilities

1. **High Performance (Multi-Level Caching & Virtual Threads):**
   * Progressive read-path architecture across four benchmarkable strategies: direct MySQL (`no-cache`), Redis L2 cache-aside (`l2-cache`), Redisson-locked L2 (`distributed-lock-l2-cache`), and in-process **Guava L1 + Redis L2 + Redisson Lock (`l1-l2-cache`)** powered by **Java 21 Virtual Threads**.
2. **High Concurrency (Distributed Locking & Backpressure):**
   * Guards cache misses against hot-key stampedes (`PRO_LOCK_KEY_ITEM{id}`) via Redisson double-checked locking (`RLock`), failing fast with **HTTP `503 Service Unavailable`** (`TicketBusyException` mapped by `TicketExceptionHandler`) when lock contention exceeds timeout thresholds.
   * *(Ticket reservation/ordering write paths and cross-instance L1 Redis Pub/Sub invalidation are planned next milestones.)*
3. **High Traffic & Observability (Metrics, Telemetry & Centralized Logging):**
   * Custom 100ms-sampled runtime telemetry (`RuntimePoolMonitor` & `TicketCacheMetrics`), **Prometheus + Grafana** dashboards (JVM, Tomcat, MySQL, Redis, Node Exporter), and an **ELK Stack** (`Elasticsearch`, `Logstash`, `Kibana`) ingesting structured JSON logs over TCP (`logback-spring.xml`).
   * *(Resilience4j `RateLimiter` and `CircuitBreaker` are configured in `application.yml` and ready to attach to endpoints.)*

---

## Measured Benchmark Progression (12-CPU Single Host)

All benchmarks were executed with **Vegeta (`v12.13.0`)** against `GET /ticket/.../1/detail/1` (`120s` sustained runs):

| Version | Strategy & Runtime | Endpoint | Max Clean Sustained RPS (`p50 < 1 ms`) | Peak Tested RPS (`100%` HTTP 200) | Report |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Baseline** | Direct MySQL (No Cache) | `/ticket/no-cache/...` | `~2,000 RPS` *(collapsed at `4,000`)* | `2,000 RPS` | [v1.0.0 Report](./docs/05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-claude.md) |
| **`v1.0.0`** | Redis L2 Cache-Aside (`10` Tomcat threads) | `/ticket/l2-cache/...` | `10,000–12,000 RPS` (`0.62 ms` `p50`) | `15,000 RPS` *(collapsed at `18k`)* | [v1.0.0 Report](./docs/05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-claude.md) |
| **`v1.1.0`** | Redis L2 + Redisson Lock (`10` vs `200` Tomcat threads) | `/ticket/distributed-lock-l2-cache/...` | `10,000 RPS` (`0.75 ms` `p50`) | `12,000 RPS` *(collapsed at `15k`)* | [v1.1.0 Report](./docs/05-performance-testing/benchmarks/v1.1.0-ticket-detail-distributed-lock-cache-tomcat-benchmark) |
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
├── performance-tests/      # Vegeta load test automation scripts and reports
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
* **Load Testing:** Vegeta `v12.13.0`, `jq`

---

## Getting Started

### Prerequisites
* Java 21+ (managed via [SDKMAN!](https://sdkman.io "SDKMAN official website"))
* Maven 3.9+
* Docker & Docker Compose
* Vegeta `v12.13.0` and `jq` *(optional, for running load tests)*

### 1. Start Backing Services & Observability Stack
```bash
docker compose -f environment/docker-compose-dev.yml up -d
```
* **MySQL:** `localhost:3316` (`vetautet`) · **Redis:** `127.0.0.1:6319`
* **Prometheus:** `http://localhost:9090` · **Grafana:** `http://localhost:3000` (`admin` / `admin`) · **Kibana:** `http://localhost:5601`

### 2. Build & Run the Application
```bash
# Clean and compile all modules
mvn clean compile

# Run the application (starts on port 1122)
mvn -pl ddd-start spring-boot:run
```

### 3. Run a Vegeta Load Test
```bash
LIVE=0 VEGETA_CPUS=12 WORKERS=12 MAX_CONNS=2000 \
RATES="15000 20000 25000" RUNS=3 DURATION=120s \
URL=http://localhost:1122/ticket/l1-l2-cache/1/detail/1 \
./performance-tests/claude-vegeta-load-test.sh
```

---

## Documentation Hub

Start at the **[Documentation Index (`docs/README.md`)](./docs/README.md)** or jump directly to:
* [System Architecture (`ARCHITECTURE.md`)](./docs/01-software-design/ARCHITECTURE.md)
* [Domain Dependency Problem](./docs/01-software-design/domain-dependency-problem.md)
* [Cache Specification (Guava L1 + Redis L2 + Redisson Lock)](./docs/02-system-design/cache/cache-specification.md)
* [ELK Stack Setup Guide](./docs/04-devops-observability/elk-setup-guide.md) & [Kibana Search Guide](./docs/04-devops-observability/kibana-search-guide.md)
* [v1.2.0 Benchmark Report (15k–25k RPS)](./docs/05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md)
