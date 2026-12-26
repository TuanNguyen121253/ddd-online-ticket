# `ddd-online-ticket` Documentation Hub

A learning and reference project for **Java 21, Spring Boot 3, Domain-Driven Design (DDD), and High-Concurrency Distributed System Design**.

* **Current Milestone:** `v1.0-redis-l2-cache` (Sustaining **10,000–12,000 RPS** at `0.52ms–0.95ms` `p50` latency)
* **AI Coding Agent Rules & Build Commands:** See [`AGENTS.md`](../AGENTS.md) in the repository root.

---

## 1. Repository & Documentation Structure

```text
ddd-online-ticket/
├── AGENTS.md                        <-- Rules, DDD invariants, and Maven/Docker commands for AI agents
├── ddd-start/                       <-- Spring Boot bootstrap & application.yml (port 1122)
├── ddd-controller/                  <-- HTTP/REST adapters & ResultMessage<T> responses
├── ddd-application/                 <-- Use cases, L1/L2 cache orchestration & DTO mapping
├── ddd-domain/                      <-- Isolated core business entities & repository contracts
├── ddd-infrastructure/              <-- MySQL JPA, Redis L2 cache & Redisson lock adapters
├── environment/                     <-- Docker Compose stack (MySQL, Redis, Prometheus, Grafana, Exporters)
├── performance-tests/               <-- Vegeta & Grafana k6 load test scripts
└── docs/
    ├── README.md                    <-- This navigation map & documentation governance guide
    ├── 00-product/                  <-- WHAT we build and how fast/reliable it must be
    ├── 01-software-design/          <-- HOW the Java DDD codebase is structured
    ├── 02-system-design/            <-- HOW the running distributed system behaves
    ├── 03-system-decisions/         <-- WHY we chose specific technologies and trade-offs
    ├── 04-devops-observability/     <-- HOW infrastructure is deployed, secured, and monitored
    ├── 05-performance-testing/      <-- WHAT we measured and how benchmarks are executed
    │   └── benchmarks/
    ├── 06-team-guidelines/          <-- HOW humans and AI agents collaborate in this repo
    ├── 07-runbooks/                 <-- WHAT to do when something breaks in dev or prod
    └── 08-incidents/                <-- WHAT broke and what we learned (postmortems)
```

---

## 2. Folder Governance: What Goes Where

| Folder | Put Here | Do Not Put Here | Update When |
| :--- | :--- | :--- | :--- |
| **`00-product`** | Business rules, traffic/latency targets (SLOs), and feature roadmap. | Technology or framework choices. | A business requirement or target changes. |
| **`01-software-design`** | DDD modules, dependency rules, object layers (`VO`/`DTO`/`Entity`), data model, API contracts. | Redis, Docker, or runtime deployment behavior. | Code structure or module boundaries change. |
| **`02-system-design`** | Caching, concurrency, distributed locks, sequence flows, Resilience4j fault tolerance. | Class-by-class Java implementation details. | Runtime architecture or inter-process flow changes. |
| **`03-system-decisions`** | One architectural decision per file, with options, trade-offs, and consequences. | Step-by-step installation tutorials. | A major choice is made *(never rewrite old ADRs; supersede them)*. |
| **`04-devops-observability`** | Docker Compose services, Prometheus, Grafana dashboards, exporters, OS permission fixes. | Load test benchmark results. | Infrastructure or monitoring setup changes. |
| **`05-performance-testing`** | Load test methodology, tool setup, and one report per measured milestone version. | General Java/Docker setup for the app. | A benchmark or stress test is executed. |
| **`06-team-guidelines`** | Developer environment setup, Git commit rules, and semantic versioning tag rules. | Emergency debugging steps. | Team workflow or repository standards change. |
| **`07-runbooks`** | Symptoms, diagnostic commands, and step-by-step fixes for broken endpoints or services. | High-level system design debates. | A new failure symptom and fix are discovered. |
| **`08-incidents`** | Timeline, evidence, root cause, and action items from outages or collapsed load tests. | Blame or unverified guesses. | After a system failure or collapsed load test. |

---

## 3. Decision Tree: Where Does a New Document Go?

### Step 1: Does it belong in `docs/` at all?

| Question | Action if "Yes" |
| :--- | :--- |
| Can it be generated directly from code (full OpenAPI schema, DDL tables, class list)? | Generate it; document only the architectural intent and rules here. |
| Is it a build, test, or formatting rule an AI agent runs on every code change? | Put it in [`AGENTS.md`](../AGENTS.md), not `docs/`. |
| Does another document already cover it? | Link to the existing document instead of duplicating it. |
| Is it a temporary scratch note or raw `.bin`/`.csv` test dump? | Keep it out of `docs/` (put raw reports in `performance-tests/reports/`). |
| Would a developer or AI agent make a wrong architectural decision without it? | **Write it in `docs/` using Step 2 below.** |

### Step 2: Which folder? *(The first "Yes" wins)*

1. Does it record something that **already broke** (postmortem)? ➔ **`08-incidents/`**
2. Will someone follow it **while something is broken** (troubleshooting)? ➔ **`07-runbooks/`**
3. Does it record a **choice between technical options**? ➔ **`03-system-decisions/`**
4. Does it report **measured throughput/latency** or how to run load tests? ➔ **`05-performance-testing/`**
5. Does it state what the **business or users require**? ➔ **`00-product/`**
6. Does it describe behavior **between processes** (JVM, Redis, MySQL, Resilience4j)? ➔ **`02-system-design/`**
7. Does it describe **code organization inside the application**? ➔ **`01-software-design/`**
8. Is it about **deploying or observing** the infrastructure? ➔ **`04-devops-observability/`**
9. Is it about **how humans and AI agents work together**? ➔ **`06-team-guidelines/`**

> *If a document matches two categories equally, it is covering two topics—split it into two focused files.*

---

## 4. Milestone Documentation Review Checklist

Review these questions before tagging any release milestone (`git tag -a`). Every **"No"** is an action item:

- [ ] Can a newcomer or AI agent reach any document within **two clicks** from this page?
- [ ] Is every architectural rule or fact written in **only one place** (Single Source of Truth)?
- [ ] Is every feature clearly marked as **`implemented`**, **`planned`**, or **`to confirm`**?
- [ ] Does every performance claim link to a benchmark report with full hardware/JVM specs?
- [ ] Do failure modes and runbooks explicitly state **what the user/client sees**?
- [ ] Does every major technology choice have a corresponding **ADR** in `03-system-decisions/`?
- [ ] Do all relative Markdown links resolve, and do all shell commands execute cleanly?

---

## 5. Master Documentation Index

*(Status legend: **implemented** = active in repo | **planned** = scheduled for upcoming milestone)*

### `00-product` — Requirements & Capacity Targets
* **[Roadmap (`roadmap.md`)](./00-product/roadmap.md)** *(implemented)* — 4-milestone product and concurrency evolution plan (`v1.0.0` to `v3.0.0`).
* **Business rules** *(planned)* — Core ticketing domain rules, inventory states, and flash-sale constraints.
* **Targets and capacity** *(planned)* — Target RPS, `p95`/`p99` latency SLOs, and concurrency capacity goals.

### `01-software-design` — Code Structure & DDD Layer Rules
* **[Architecture (`ARCHITECTURE.md`)](./01-software-design/ARCHITECTURE.md)** *(implemented)* — 5-module DDD dependency graph (`ddd-start` ➔ `ddd-domain`) and Spring stereotype conventions (`@Service` vs. `@Component`).
* **[Object layers (`object-layer-architecture.md`)](./01-software-design/object-layer-architecture.md)** *(implemented)* — Separation rules for `VO`, `DTO`, `Command`, `Query`, and `Entity` objects.
* **[Data model (`data-model.md`)](./01-software-design/data-model.md)** *(implemented)* — Core MySQL relational schema and entity relationships.
* **[API contract (`api-contract.md`)](./01-software-design/api-contract.md)** *(implemented)* — REST endpoint specifications and `ResultMessage<T>` error codes.
* **[Domain dependency problem (`domain-dependency-problem.md`)](./01-software-design/domain-dependency-problem.md)** *(implemented)* — Why `ddd-domain` depends on JPA and Spring, and the proposed fix.

### `02-system-design` — Distributed Systems, Caching & Resilience
* **[Caching and concurrency (`caching-and-concurrency-design.md`)](./02-system-design/caching-and-concurrency-design.md)** *(implemented)* — Multi-level cache architecture (L1/L2), Redisson distributed locks, and defenses against Cache Penetration, Stampede, and Avalanche.
* **[Cache specification (`cache-specification.md`)](./02-system-design/cache-specification.md)** *(implemented)* — Exact Redis key prefixes (`PRO_TICKET:ITEM:{id}`), Jackson serialization rules, connection limits (`10,000` Redis vs. `151` MySQL), and `v1.1.0` lock remediation plan.
* **[Resilience and fault tolerance (`resilience-and-fault-tolerance.md`)](./02-system-design/resilience-and-fault-tolerance.md)** *(implemented)* — Resilience4j Circuit Breaker and Rate Limiter design to prevent cascading downstream failures.
* **Request flows** *(planned)* — End-to-end sequence diagrams for read-through caching and locked cache rebuilds.

### `03-system-decisions` — System Architecture Decision Records
* **001: Adopt Redis L2 cache** *(planned)* — Why Redis L2 read-through caching was chosen over direct MySQL connection pool scaling.

### `04-devops-observability` — Infrastructure & Monitoring
* **[Infrastructure guide (`infrastructure-guide.md`)](./04-devops-observability/infrastructure-guide.md)** *(implemented)* — Overview of local Docker Compose services (`environment/docker-compose-dev.yml`).
* **[Grafana dashboard setup (`grafana-dashboard-setup.md`)](./04-devops-observability/grafana-dashboard-setup.md)** *(implemented)* — Connecting Grafana (`:3000`) to Prometheus and importing Node Exporter (`1860`) and Spring Boot 3 (`19004`) dashboards.
* **[MySQL exporter setup (`mysqld-exporter-setup.md`)](./04-devops-observability/mysqld-exporter-setup.md)** *(implemented)* — Configuring `mysqld_exporter` (`:9104`), `.my.cnf` mounts, and Grafana MySQL Dashboard (`7362`).
* **[Docker permissions on Ubuntu (`docker-ubuntu-permissions.md`)](./04-devops-observability/docker-ubuntu-permissions.md)** *(implemented)* — Resolving root-owned bind-mount folders (`chown -R 1000:1000` and named volumes).

### `05-performance-testing` — Load Testing & Empirical Benchmarks
* **[Load testing setup (`load-testing-setup.md`)](./05-performance-testing/load-testing-setup.md)** *(implemented)* — Installing Vegeta `v12.13.0` and Grafana k6 on Ubuntu + `ulimit -n 65535` socket tuning.
* **[Benchmark guide (`ticket-detail-benchmark-guide.md`)](./05-performance-testing/ticket-detail-benchmark-guide.md)** *(implemented)* — Running step-up attacks and interpreting `p50`/`p95`/`p99` percentiles alongside Grafana panels.
* **[Load generator limits (`load-generator-bottleneck-guide.md`)](./05-performance-testing/load-generator-bottleneck-guide.md)** *(implemented)* — Preventing single-host CPU/Kitty crashes at 10k+ RPS (`LIVE=0` mode and `sysctl` TCP reuse).
* **[v1.0 report: Redis L2 cache (`benchmarks/v1.0-ticket-detail-redis-l2.md`)](./05-performance-testing/benchmarks/v1.0-ticket-detail-redis-l2.md)** *(implemented)* — Milestone `v1.0` benchmark proving **10,000–12,000 RPS (`0.52ms–0.95ms` `p50`)** vs. `2,000 RPS` direct MySQL ceiling.

### `06-team-guidelines` — Onboarding & Collaboration Standards
* **[Developer setup (`developer-environment-setup.md`)](./06-team-guidelines/developer-environment-setup.md)** *(implemented)* — Local installation checklist for OpenJDK 21, Docker, Git, and Redis.
* **[Commit guidelines (`git-commit-guidelines.md`)](./06-team-guidelines/git-commit-guidelines.md)** *(implemented)* — Conventional Commits v1.0.0, 50/72 rule, DDD module scopes, and DevOps/SRE `ops:` conventions.
* **[Tagging guidelines (`git-tagging-guidelines.md`)](./06-team-guidelines/git-tagging-guidelines.md)** *(implemented)* — SemVer annotated tag conventions (`git tag -a`) for architecture and benchmark milestones.

### `07-runbooks` — Operational & Debugging Playbooks
* **[Local observability (`local-observability-runbook.md`)](./07-runbooks/local-observability-runbook.md)** *(implemented)* — Starting Docker + Spring Boot and verifying `/actuator/prometheus` and Prometheus targets (`:9090`).
* **[API debugging (`api-debugging-runbook.md`)](./07-runbooks/api-debugging-runbook.md)** *(implemented)* — Top-down troubleshooting checklist across Controller, Redis, JPA, and MySQL.
* **[Ticket detail API (`ticket-detail-api-runbook.md`)](./07-runbooks/ticket-detail-api-runbook.md)** *(implemented)* — End-to-end call chain, class map, and error resolution guide for `TicketDetailController`.

### `08-incidents` — Postmortems & Load Test Collapses
* **Postmortem template** *(planned)* — Standard template for recording root cause, timeline, and preventive actions after failures.
