# `ddd-online-ticket` Documentation Hub

A learning project for **Java 21, Spring Boot 3, Domain-Driven Design (DDD) and high-concurrency, distributed system design**.

- **Current milestone:** `v1.3.0`, ELK Stack centralized logging (Elasticsearch `7.17.25`, Logstash `7.17.25`, Kibana `7.17.25` + `LogstashTcpSocketAppender`) on top of `v1.2.0` Guava L1 + locked Redis L2 + Java 21 Virtual Threads (**20,000 RPS** with 100% HTTP 200 success, `p50 0.73 ms`, `p99 102.6–114.6 ms`; up to **24,560 RPS** peak — see [v1.2 report](./05-performance-testing/benchmarks/v1.2-ticket-detail-l1-l2-cache.md)).
- **Rules and build commands for AI agents:** [`agents/AGENTS.md`](../agents/AGENTS.md)

## Start here

| You are | Read in this order |
| --- | --- |
| New to the project | [Architecture](./01-software-design/ARCHITECTURE.md) → [Request flows](./02-system-design/request-flows.md) → [Roadmap](./00-product/roadmap.md) |
| An AI coding agent | [`agents/AGENTS.md`](../agents/AGENTS.md) → [Architecture](./01-software-design/ARCHITECTURE.md) → [Business rules](./00-product/business-rules.md) |
| Fixing a problem | [API debugging](./07-runbooks/api-debugging-runbook.md) → [Ticket detail API](./07-runbooks/ticket-detail-api-runbook.md) |

---

## 1. Repository and documentation structure

```text
ddd-online-ticket/
├── agents/
│   └── AGENTS.md              rules and commands for AI agents
├── ddd-start/                 Spring Boot bootstrap, application.yml (port 1122), logback-spring.xml
├── ddd-controller/            HTTP adapters, ResultMessage<T>
├── ddd-application/           use cases, L1 Guava + L2 Redis cache orchestration, DTO mapping
├── ddd-domain/                core entities and repository interfaces
├── ddd-infrastructure/        MySQL, Redis and Redisson adapters
├── environment/               Docker Compose stack (MySQL, Redis, Prometheus, Grafana, ELK)
├── performance-tests/         load test scripts
│   └── reports/               raw load test output (large files stay out of Git)
└── docs/
    ├── README.md              this map
    ├── 00-product/                 WHAT we build and how good it must be
    ├── 01-software-design/         HOW the code is structured
    ├── 02-system-design/           HOW the running system behaves
    ├── 03-system-decisions/        WHY we chose it, system architecture/design decision and tradeoffs
    ├── 04-devops-observability/    HOW it is deployed and watched
    ├── 05-performance-testing/     WHAT we measured
    │   └── benchmarks/
    ├── 06-team-guidelines/         HOW humans and AI agents work together
    ├── 07-runbooks/                WHAT to do when something breaks
    └── 08-incidents/               WHAT broke and what we learned
```

---

## 2. What goes where

| Folder | Put here | Do not put here | Update when |
| --- | --- | --- | --- |
| `00-product` | Business rules, traffic and latency targets, roadmap | Technology choices | A requirement or target changes |
| `01-software-design` | Modules, dependency rules, object layers, data model, API contract | Redis, Docker or deployment behavior | Code structure changes |
| `02-system-design` | Caching, concurrency, locks, request flows, fault tolerance | Class-by-class details | Runtime behavior changes |
| `03-system-decisions` | One decision per file: options, trade-offs, consequences | Installation steps | A major choice is made (supersede old ADRs, do not rewrite them) |
| `04-devops-observability` | Docker Compose, Prometheus, Grafana, ELK, exporters, permission fixes | Benchmark results | Infrastructure or monitoring changes |
| `05-performance-testing` | Method, tool setup, one report per measured version | General app setup | A load test is run |
| `06-team-guidelines` | Developer setup, commit and tagging rules | Emergency steps | Team workflow changes |
| `07-runbooks` | Symptoms, diagnostic commands, fixes | Design debates | A new symptom and fix are found |
| `08-incidents` | Timeline, evidence, cause, actions | Blame or guesses presented as fact | After a failure or collapsed load test |

---

## 3. Where does a new document go?

### Step 1: does it belong in `docs/`?

| Question | If yes |
| --- | --- |
| Can it be generated from code (API schema, table definitions, class list)? | Generate it; document only intent and rules |
| Is it a command or rule an agent applies on every change? | Put it in `agents/AGENTS.md` |
| Does another document already cover it? | Link to it |
| Is it a scratch note or raw test output? | Keep it out of `docs/` (raw test output goes in `performance-tests/reports/`) |
| Would a developer or agent make a wrong decision without it? | Write it, using step 2 |

### Step 2: which folder? The first "yes" wins.

1. Does it record something that **already broke**? `08-incidents/`
2. Will someone follow it **while something is broken**? `07-runbooks/`
3. Does it record a **choice between options**? `03-system-decisions/`
4. Does it report **measurements** or how to take them? `05-performance-testing/`
5. Does it state what the **business or users need**? `00-product/`
6. Does it describe **runtime behavior** (requests, caching, locks, failures, traffic between services)? `02-system-design/`
7. Does it describe **how the code is organized**? `01-software-design/`
8. Is it about **deploying or observing**? `04-devops-observability/`
9. Is it about **how people and agents work**? `06-team-guidelines/`

If two fit equally, the document covers two topics. Split it.

---

## 4. Review before each milestone tag

Every unticked box is an action.

- [ ] Any document can be reached within two clicks from this page
- [ ] Each fact is written in only one place
- [ ] Each feature is marked implemented, planned or to confirm
- [ ] Each performance claim links to a report with hardware and JVM settings
- [ ] Failure cases say what the user sees
- [ ] Each major technology choice has an ADR
- [ ] All links resolve and all commands run
- [ ] No `VERIFY` marker is left unresolved

---

## 5. Feature status

This table is about the **software**. The index below is about the **documents**.

| Feature | Status | Evidence |
| --- | --- | --- |
| Resilience4j circuit breaker and rate limiter | Configured, not used by any endpoint | Instances in `application.yml`; not attached to `TicketDetailController` |
| Direct MySQL read | Implemented | Load tested (`/ticket/no-cache/...`) |
| Redis cached read (L2) | Implemented | Load tested (`/ticket/l2-cache/...`) |
| Redisson distributed lock | Implemented | Load tested (`/ticket/distributed-lock-l2-cache/...`) |
| L1 local cache (Guava) + Java 21 Virtual Threads | Implemented | Load tested up to 24.5k RPS ([v1.2 report](./05-performance-testing/benchmarks/v1.2-ticket-detail-l1-l2-cache.md)) |
| Centralized logging (ELK Stack + Logback TCP) | Implemented | `environment/docker-compose-dev.yml` + `logback-spring.xml` (`pre-ticket-*`) |
| Cross-instance L1 invalidation (Redis Pub/Sub) | Planned | Single-instance 10-minute write TTL only |
| Safe ordering (no overselling) | Planned |     |
| Several app instances | Planned |     |

---

## 6. Document index

**Exists:** listed in your original index. **Draft:** new, with proposed or blank values `[VERIFY 4]`.

### `00-product`: requirements and targets

| Document | Covers | Document status |
| --- | --- | --- |
| [Business rules](./00-product/business-rules.md) | Stock, orders, reservations | Draft |
| [Targets and capacity](./00-product/slo-and-capacity.md) | RPS, p99 and availability targets | Draft |
| [Roadmap](./00-product/roadmap.md) | Versions and the question each answers | Draft |

### `01-software-design`: code structure

| Document | Covers | Document status |
| --- | --- | --- |
| [Architecture](./01-software-design/ARCHITECTURE.md) | Module dependencies, packages, stereotypes | Exists |
| [Object layers](./01-software-design/object-layer-architecture.md) | VO, DTO, Command, Query, Entity | Exists |
| [Data model](./01-software-design/data-model.md) | Tables, ownership, indexes | Exists |
| [API contract](./01-software-design/api-contract.md) | Endpoints and error codes | Exists |
| [Domain dependency problem](./01-software-design/domain-dependency-problem.md) | Why the domain depends on JPA and Spring, and the fix | Exists |

### `02-system-design`: runtime behavior

| Document | Covers | Document status |
| --- | --- | --- |
| [Caching and concurrency](./02-system-design/caching-and-concurrency-design.md) | L1 and L2 strategy, locks, penetration, stampede, avalanche | Exists |
| [Resilience](./02-system-design/resilience-and-fault-tolerance.md) | Circuit breaker and rate limiter design | Exists |
| [Cache specification](./02-system-design/cache/cache-specification.md) | L1 Guava + L2 Redis keys, TTL, lock keys, invalidation, failures | Exists |
| [Request flows](./02-system-design/request-flows.md) | Cache hit, cache miss, order | Draft |

### `03-system-decisions`:

| Document | Covers | Document status |
| --- | --- | --- |
| [001: Redis L2 cache](./03-system-decisions/001-adopt-redis-l2-cache.md) | Context, trade-offs, consequences | Exists `[VERIFY 5]` |

### `04-devops-observability`: infrastructure and monitoring

| Document | Covers | Document status |
| --- | --- | --- |
| [Infrastructure guide](./04-devops-observability/infrastructure-guide.md) | `environment/docker-compose-dev.yml` services | Exists |
| [Grafana dashboards](./04-devops-observability/grafana-dashboard-setup.md) | Port 3000; dashboards 1860 and 19004 | Exists |
| [MySQL exporter](./04-devops-observability/mysqld-exporter-setup.md) | Port 9104, `.my.cnf`, dashboard 7362 | Exists |
| [Docker permissions on Ubuntu](./04-devops-observability/docker-ubuntu-permission-data.md) | Root-owned bind mounts | Exists |
| [ELK setup guide](./04-devops-observability/elk-setup-guide.md) | Elasticsearch, Logstash (`:5044`), Kibana (`:5601`), `logback-spring.xml` | Exists |
| [Kibana search guide](./04-devops-observability/kibana-search-guide.md) | Querying `pre-ticket-*` (`mv_message`, `mv_logger`) in Discover vs. Dev Tools | Exists |

### `05-performance-testing`: load tests

| Document | Covers | Document status |
| --- | --- | --- |
| [Load testing setup](./05-performance-testing/load-testing-installation-setup.md) | Vegeta 12.13.0, k6, `ulimit -n 65535` | Exists |
| [Benchmark guide](./05-performance-testing/ticket-detail-benchmark-guide-gemini.md) | Step-up tests and percentiles | Exists |
| [Load generator limits](./05-performance-testing/load-generator-vegeta-plot-bottleneck-guide.md) | Single-host limits, `LIVE=0` | Exists |
| [v1.0 report: Redis L2](./05-performance-testing/benchmarks/v1.1.0-ticket-detail-distributed-lock-cache-tomcat-benchmark.md) | Cached read vs direct MySQL: cache 10,000 RPS; MySQL passed 2,000 and collapsed at 4,000 | Exists `[VERIFY 6]` |
| [v1.2 report: Guava L1 + Redis L2](./05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md) | Guava L1 + locked Redis L2 + Virtual Threads: 100% success at 15k–24.5k RPS (`0.73ms` p50 at 20k) | Exists |

### `06-team-guidelines`: how we work

| Document | Covers | Document status |
| --- | --- | --- |
| [Developer setup](./06-team-guidelines/developer-environment-setup.md) | JDK 21, Docker, Git, Redis | Exists |
| [Commit guidelines](./06-team-guidelines/git-commit-guidelines.md) | Conventional Commits, `ops:` scopes | Exists |
| [Tagging guidelines](./06-team-guidelines/git-tagging-guidelines.md) | SemVer annotated tags | Exists |

### `07-runbooks`: when something breaks

| Document | Covers | Document status |
| --- | --- | --- |
| [Local observability](./07-runbooks/local-observability-runbook.md) | `/actuator/prometheus` and targets on port 9090 | Exists `[VERIFY 7]` |
| [API debugging](./07-runbooks/api-debugging-runbook.md) | Controller, Redis, JPA, MySQL checks | Exists `[VERIFY 7]` |
| [Ticket detail API](./07-runbooks/ticket-detail-api-runbook.md) | Call chain and errors | Exists `[VERIFY 7]` |

### `08-incidents`: postmortems

| Document | Covers | Document status |
| --- | --- | --- |
| [Postmortem template](./08-incidents/postmortem-template.md) | Timeline, evidence, cause, actions | Draft |
