# Git Commit Message Guidelines & AI Agent Rules (`ddd-online-ticket`)

This document defines the standardized Git commit message format for human contributors and **AI Coding Agents** working on this repository. It combines the [Conventional Commits v1.0.0 Specification](https://www.conventionalcommits.org/en/v1.0.0/), the **50/72 formatting rule**, and modern **DevOps / Site Reliability Engineering (SRE)** extensions.

---

## 1. Core Commit Structure

Every commit message must follow this exact three-part layout:

```text
<type>(<scope>)[!]: <description>

[optional body]

[optional footer(s)]
```

### Formatting & Style Rules (50/72 Rule)
1. **Header (`<type>(<scope>): <description>`)**:
   * **Length:** Keep under **50 characters** (hard cap at 72 characters so GitHub/GitLab UIs do not truncate).
   * **Mood & Tense:** Write `<description>` in the **imperative, present tense** (*"add"* instead of *"added"* or *"adds"*). Test: *"If applied, this commit will `<description>`"*.
   * **Casing & Punctuation:** Start `<description>` with a lowercase letter and omit the trailing period (`.`).
   * **Breaking Changes:** Append `!` right before the colon (`feat(api)!: ...`) if the commit breaks backward compatibility.
2. **Body**:
   * Separate from the header with **one blank line**.
   * Wrap lines at **72 characters**.
   * Explain **what** changed and **why** (business or architectural motivation), rather than repeating the line-by-line code diff. Use `- ` bullet points for multi-file or multi-step changes.
3. **Footer(s)**:
   * Separate from the body with **one blank line**.
   * Use standard Git trailers such as `Closes #123`, `Refs: #456`, `BREAKING CHANGE: <details>`, or `Purpose: <context>`.

---

## 2. Standard Commit Types (Application & DDD Modules)

Use these core types for Java application code (`ddd-domain`, `ddd-application`, `ddd-infrastructure`, `ddd-controller`, `ddd-start`) and documentation:

| Type | SemVer Impact | When to Use | Example |
| :--- | :--- | :--- | :--- |
| **`feat`** | `MINOR` | New user-facing feature, API endpoint, domain entity, or business capability. | `feat(ddd-controller): expose GET /ticket/{activityId}/detail/{id}` |
| **`fix`** | `PATCH` | Bug fix or runtime error resolution in production code. | `fix(ddd-infrastructure): register JavaTimeModule in Redis ObjectMapper` |
| **`refactor`** | None | Restructuring code (e.g., DDD package reorganization, constructor injection) without changing behavior. | `refactor(ddd-infrastructure): replace field injection with @RequiredArgsConstructor` |
| **`perf`** | `PATCH` | Performance optimization (e.g., adding L2 Redis cache, tuning connection pools). | `perf(ddd-application): add Redis L2 read-through cache for TicketDetail` |
| **`test`** | None | Adding or updating unit/integration tests without touching production code. | `test(ddd-domain): add unit tests for TicketDetailDomainServiceImpl` |
| **`docs`** | None | Documentation-only changes (`../../README.md`, `ARCHITECTURE.md`, Javadocs, runbooks). | `docs(architecture): document DDD module dependency chain` |
| **`build`** | None | Build system (`../../pom.xml`, `build.gradle`), Maven/Gradle dependencies, or `Dockerfile` changes. | `build(ddd-infrastructure): add mysql-connector-j runtime dependency` |
| **`style`** | None | Formatting, whitespace, missing semicolons, or Checkstyle fixes with zero logic change. | `style(ddd-domain): format TicketDetail entity imports` |
| **`revert`** | Varies | Reverting a previous commit (include the reverted commit hash in the body). | `revert: feat(ddd-application): enable L1 local cache` |

---

## 3. Infrastructure, DevOps & SRE Conventions: `chore(infra)` vs. `ops`

In real-world projects, infrastructure, containerization (`../../environment/docker-compose-dev.yml`), and observability stacks (Prometheus, Grafana, Kibana, MySQL Exporter) follow two accepted conventions. Choose consistently based on team tooling:

### Comparison: Traditional `chore(infra)` vs. Modern DevOps/SRE `ops`

| Aspect | Traditional Standard: `chore(infra)` / `chore(env)` | Modern DevOps & SRE Standard: `ops` / `infra` |
| :--- | :--- | :--- |
| **Origin** | Original Angular / Conventional Commits v1.0.0 base types (`chore` covers all non-app maintenance). | Custom extension adopted by SRE, Platform Engineering, and GitOps teams to separate operational risk from routine cleanup. |
| **Tooling Compatibility** | **100% out-of-the-box support** in all IDE plugins (JetBrains, VS Code) and default Commitlint presets. | Supported by Commitlint / Semantic Release, **requires adding `ops` to custom type configs**. |
| **Incident & Audit Filtering** | Mixed with routine maintenance (`chore: update .gitignore`, `chore: bump version`) in `git log`. | Cleanly isolated (`git log --grep="^ops"`) during production incidents to audit infrastructure, scaling, and alerting changes. |

### When to Use Each in This Project

* **Use `chore(infra):` (or `chore(env):`) when:**
  * Setting up local developer environment files (`../../environment/docker-compose-dev.yml`, `../../.gitignore`, local database init scripts).
  * Updating routine repository configs or Spring Boot local properties (`application.yml`).
  * *Example:* `chore(infra): add docker mysql service, init script, and ignore db data`
* **Use `ops(<scope>):` when:**
  * Adding or modifying **observability & monitoring stacks** (Prometheus scrape targets, Grafana dashboards, MySQL Exporter, Redis Exporter, Kibana/ELK).
  * Changing production runtime infrastructure, clustering/replication (Redis Sentinel/Cluster), resource limits, health checks, or deployment manifests (Kubernetes, Terraform).
  * *Example:* `ops(observability): add Prometheus and Grafana monitoring stack`
* **Use `ci(<scope>):` when:**
  * Modifying CI/CD automation pipelines (GitHub Actions, GitLab CI, Jenkinsfiles).
  * *Example:* `ci(github): add maven build and commitlint check workflow`

---

## 4. Scopes for `ddd-online-ticket`

Always use a clear, lowercase scope matching the affected DDD module or functional domain:

* **DDD Modules:** `ddd-start`, `ddd-controller`, `ddd-application`, `ddd-domain`, `ddd-infrastructure`
* **Functional / Domain Areas:** `ticket`, `order`, `auth`, `cache`, `lock`
* **Infrastructure, Docs & Root:** `infra`, `observability`, `docker`, `architecture`, `guides`, `root`

---

## 5. Atomic Commit Strategy (Learning vs. Production Teams)

* **Production Teams (Vertical Slice):** Group all layers (`ddd-domain` ➔ `ddd-infrastructure` ➔ `ddd-application` ➔ `ddd-controller`) needed to deliver one working API endpoint into a single cohesive `feat(<domain>):` commit so pull requests and rollbacks remain atomic.
* **Large Refactors / Learning Deep-Dives (Layer-by-Layer Split):** Split inside-out (`ddd-domain` ➔ `ddd-infrastructure` ➔ `ddd-application` ➔ `ddd-controller` ➔ `ddd-start` ➔ `docs`) so every commit compiles independently and documents architectural boundaries.

---

## 6. AI Agent Prompt / System Instruction Block

> **Instructions for AI Agents (JetBrains AI, GitHub Copilot, Cursor, Claude):**
> When generating Git commit messages and proposing changes for this repository, strictly adhere to the following rules:
> 1. Never assume missing context; ask the user before writing code or configuration when details are unspecified.
> 2. Format the commit header as `<type>(<scope>): <imperative lowercase description>` under 50 characters with no trailing period.
> 3. Allowed `<type>` values: `feat`, `fix`, `refactor`, `perf`, `test`, `docs`, `build`, `style`, `ci`, `chore`, `ops`, `revert`.
> 4. Use `ops(<scope>):` for observability (Prometheus, Grafana, Kibana, exporters), Redis/MySQL clustering, and production runtime operations; use `chore(infra):` for local developer Docker setup and `../../.gitignore` maintenance.
> 5. Include a blank line followed by concise `- ` bullet points wrapped at 72 characters explaining **what** changed and **why**.
> 6. Never mix unrelated concerns (e.g., do not combine `docs` or `chore` changes into a `feat` commit).
> 7. Always conclude every response containing code, infrastructure, or documentation changes with:
>    - The exact **Commit Message** to use.
>    - The **Documentation Impact Checklist** listing which files under `..` (and `docs/README.md` Section 5 if a file's status or existence changes) must be updated according to `docs/README.md`.
