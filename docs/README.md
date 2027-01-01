# `ddd-online-ticket` Documentation Hub

A learning project for **Java 21, Spring Boot 3, Domain-Driven Design (DDD) and high-concurrency, distributed system design**.

[Project overview and setup](../README.md) · [Load tests](../performance-tests/README.md) · [Codex workflow](../agents/openai/README.md)

## Start here

| You are | Read in this order |
| --- | --- |
| New to the project | [Architecture](./01-software-design/ARCHITECTURE.md) → [API contract](./01-software-design/api-contract.md) → [Roadmap](./00-product/roadmap.md) |
| An AI coding agent | [Root instructions](../AGENTS.md) → [Project conventions](../agents/AGENTS.md) |
| Fixing a problem | [API debugging](./07-runbooks/redis-mysql-debugging-guide.md) → [Ticket detail API](./07-runbooks/TicketDetailController.md) |

---

## 1. Repository and documentation structure

```text
ddd-online-ticket/
├── AGENTS.md                  repository-wide instructions
├── agents/
│   ├── openai/                Codex model selection and execution policies
│   └── AGENTS.md              rules and commands for AI agents
├── ddd-start/                 Spring Boot bootstrap, application.yml (port 1122), logback-spring.xml
├── ddd-controller/            HTTP adapters, ResultMessage<T>
├── ddd-application/           use cases, L1 Guava + L2 Redis cache orchestration, DTO mapping
├── ddd-domain/                core entities and repository interfaces
├── ddd-infrastructure/        MySQL, Redis and Redisson adapters
├── environment/               Docker Compose stack (MySQL, Redis, Prometheus, Grafana, ELK)
├── performance-tests/         load test scripts and plans
│   ├── vegeta/                fixed-rate benchmarks and ignored reports
│   ├── jmeter/plans/          stock deduction and lecture plans
│   └── k6/                    optional ramp scripts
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
    ├── 08-incidents/               WHAT broke and what we learned
    └── learning/                  Numbered walkthroughs and experiments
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
| `learning` | Numbered walkthroughs and experiments | Production deployment records | A learning topic is documented |

---

## 3. Where does a new document go?

### Step 1: does it belong in `docs/`?

| Question | If yes |
| --- | --- |
| Can it be generated from code (API schema, table definitions, class list)? | Generate it; document only intent and rules |
| Is it a command or rule an agent applies on every change? | Use `AGENTS.md` for activation and `agents/AGENTS.md` for project rules |
| Does another document already cover it? | Link to it |
| Is it a scratch note or raw test output? | Store raw output in the tool’s ignored `reports/` folder under `performance-tests/` |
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
| L1 local cache (Guava) + Java 21 Virtual Threads | Implemented | Load tested up to 24.5k RPS ([v1.2 report](./05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md)) |
| Centralized logging (ELK Stack + Logback TCP) | Implemented | `environment/docker-compose-dev.yml` + `logback-spring.xml` (`pre-ticket-*`) |
| Version-aware ticket reads | Implemented | Optional `version` on `GET /ticket/{ticketId}/detail/{detailId}` and a five-minute local cache |
| Cross-instance L1 invalidation (Redis Pub/Sub) | Planned | Local expiry and client version checks do not broadcast updates |
| Stock deduction | Experimental | [Level 1 API and known risks](./01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code). Full order processing remains planned. |
| Multiple app instances | Setup documented | [NGINX guide](./04-devops-observability/high-consistency/multi-instance-nginx-setup.md) |

---

## 6. Document index

The links below cover the Markdown files in each topic folder. The
[earlier index](README-gemini.md) and [merge review](README-review-claude.md)
are historical references.

### 00 · Product

- [Roadmap](./00-product/roadmap.md)

### 01 · Software design

- [Module architecture](./01-software-design/ARCHITECTURE.md)
- [API contract](./01-software-design/api-contract.md)
- [Data model](./01-software-design/data-model.md)
- [Domain dependencies on Spring and JPA](./01-software-design/domain-dependency-problem.md)
- [Object layers and mapping](./01-software-design/object-layer-architecture.md)

### 02 · System design

- [Cache specification](./02-system-design/cache/cache-specification.md)
- [Multi-level cache consistency](./02-system-design/cache/multi-level-cache-consistency.md)
- [Caching and concurrency (Claude)](./02-system-design/caching-concurrency-and-distributed-design-claude.md)
- [Caching and concurrency (Gemini)](./02-system-design/caching-concurrency-and-distributed-design-gemini.md)
- [Circuit breaker](./02-system-design/resilience4j-high-traffic-circuit-breaker.md)
- [Rate limiter](./02-system-design/resilience4j-high-traffic-ratelimiter-config.md)

### 03 · System decisions

Reserved for future architecture decision records.

### 04 · DevOps and observability

- [Run Docker Compose](./04-devops-observability/docker-how-to-run.md)
- [Docker data permissions on Ubuntu](./04-devops-observability/docker-ubuntu-permission-data.md)
- [ELK setup](./04-devops-observability/elk-setup-guide.md)
- [Grafana dashboards](./04-devops-observability/grafana-dashboard-setup.md)
- [Multiple instances with NGINX](./04-devops-observability/high-consistency/multi-instance-nginx-setup.md)
- [Kibana searches](./04-devops-observability/kibana-search-guide.md)
- [MySQL exporter](./04-devops-observability/mysqld-exporter-setup.md)
- [Prometheus runbook](./04-devops-observability/prometheus-runbook.md)
- [Redis exporter](./04-devops-observability/redis-exporter-setup.md)

### 05 · Performance testing

- [JMeter stock deduction results](./05-performance-testing/benchmarks/jmeter-stock-deduction-results.md)
- [v1.0.0 · Redis vs MySQL (Claude)](./05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-claude.md)
- [v1.0.0 · Redis vs MySQL (Gemini)](./05-performance-testing/benchmarks/ticket-detail-cache-vs-mysql-benchmark-v1.0.0-gemini.md)
- [v1.1.0 · Distributed locking and Tomcat](./05-performance-testing/benchmarks/v1.1.0-ticket-detail-distributed-lock-cache-tomcat-benchmark.md)
- [v1.2.0 · Guava, Redis and virtual threads](./05-performance-testing/benchmarks/v1.2.0-ticket-detail-l1-l2-cache-benchmark.md)
- [Vegeta plotting bottlenecks](./05-performance-testing/load-generator-vegeta-plot-bottleneck-guide.md)
- [Tool installation](./05-performance-testing/load-testing-installation-setup.md)
- [Load testing methodology](./05-performance-testing/load-testing-methodology.md)
- [Runnable JMeter and Vegeta plans](../performance-tests/README.md)
- [Performance testing architecture (Claude)](./05-performance-testing/performance-testing-architecture-guideline-claude.md)
- [Performance testing architecture (Gemini)](./05-performance-testing/performance-testing-architecture-guideline-gemini.md)
- [Ticket detail benchmark guide](./05-performance-testing/ticket-detail-benchmark-guide-gemini.md)

### 06 · Team guidelines

- [Docker installation](./06-team-guidelines/docker-installation.md)
- [Commit guidelines](./06-team-guidelines/git-commit-guidelines.md)
- [Tagging guidelines](./06-team-guidelines/git-tagging-guidelines.md)
- [GitHub remote setup](./06-team-guidelines/github-remote-setup.md)

### 07 · Runbooks

- [Ticket detail controller](./07-runbooks/TicketDetailController.md)
- [Local observability](./07-runbooks/local-observability-runbook.md)
- [Redis and MySQL debugging](./07-runbooks/redis-mysql-debugging-guide.md)

### 08 · Incidents

Reserved for future incident reports.

### Learning

- [0001 · Ticket order stock deduction](./learning/0001-ticket-order-stock-deduction.md)
- [0002 · Add a MySQL column while the application is online](./learning/0002-add-a-mysql-column-online.md)
