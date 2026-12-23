# Git Tagging & Release Milestone Guidelines (`ddd-online-ticket`)

**Audience:** Human Developers & AI Coding Agents  
**Standard:** Semantic Versioning (`SemVer 2.0.0`) + Annotated Git Tags  
**Purpose:** Define what Git tags are, when to create them, how to write clear milestone release notes, and how to manage or push tags safely.

---

## 1. What Is a Git Tag?

A **Git tag** is a permanent, human-readable bookmark pointing to a specific commit in your repository's history. Unlike a branch (which moves forward automatically every time you make a new commit), a tag stays locked onto the exact commit where a milestone or release was achieved.

### Lightweight vs. Annotated Tags (Always Use Annotated)

| Type | Command | Metadata Stored | When to Use |
| :--- | :--- | :--- | :--- |
| **Annotated Tag** *(Recommended)* | `git tag -a <tag> -m "..."` | Tag name, tagger name/email, date, GPG signature, and multi-line release notes. | **Always use for milestones and releases** (`v1.0-redis-l2-cache`). |
| **Lightweight Tag** | `git tag <tag>` | Only a pointer to a commit hash (no message or author). | Temporary local bookmarks only; avoid in shared repositories. |

---

## 2. When to Create a Git Tag

Create an annotated Git tag whenever you reach a **verified, working architectural or performance milestone**—especially right *before* starting major refactoring or adding a new architectural layer:

1. **Performance & Benchmark Milestones:** After verifying a system upgrade with load tests (e.g., `v1.0-redis-l2-cache` after proving 10,000+ RPS).
2. **Major Feature Completions:** When an end-to-end vertical slice is complete, tested, and documented (e.g., `v0.1-mysql-crud`).
3. **Pre-Refactor Safety Checkpoints:** Before introducing complex changes like L1 in-memory caching, distributed locks, or Kafka/RabbitMQ messaging, so you can easily compare benchmarks (`v1.0` vs. `v2.0`) or roll back cleanly.

---

## 3. Naming Convention (Semantic Versioning + Milestone Suffix)

Follow **`v<MAJOR>.<MINOR>.<PATCH>[-<milestone-label>]`**:

* **`MAJOR` (`v1.0`, `v2.0`):** Major architectural milestone or breaking API/infrastructure shift (e.g., introducing L2 Redis cache or L1+L2 distributed locking).
* **`MINOR` (`v1.1`, `v1.2`):** Backward-compatible feature additions or observability upgrades (e.g., adding Prometheus & Grafana dashboards).
* **`PATCH` (`v1.0.1`):** Bug fixes or configuration patches on an existing milestone.

### Project Milestone Examples
* `v0.1.0-mysql-baseline` — Initial DDD layered structure with MySQL 8.0 persistence (`2,000 RPS` ceiling).
* `v1.0.0-redis-l2-cache` — Added Redis L2 read-through cache and observability stack (`10,000+ RPS` sustained).
* `v2.0.0-l1-l2-distributed-lock` — Added Caffeine/Guava L1 cache, Redisson `RLock`, and cache penetration protection.

---

## 4. Essential Git Tag Commands

### Create an Annotated Tag on the Latest Commit
```bash
git tag -a v1.0.0-redis-l2-cache -m "Milestone v1.0.0: Redis L2 cache sustaining 10,000+ RPS (0.62ms p50)

Achievements:
- Sustained 10,000-12,000 RPS at 100% success rate with zero active MySQL connections
- Added Prometheus, Grafana, Node Exporter, and MySQL Exporter observability stack

Next Improvements:
- Add Redisson double-checked distributed lock and short-TTL null markers
- Add L1 in-memory local cache (Caffeine/Guava) in front of Redis"
```

### Tag an Older Commit (Using Commit Hash)
```bash
git tag -a v0.1.0-mysql-baseline <commit-hash> -m "Milestone v0.1.0: Initial DDD MySQL baseline"
```

### List & Inspect Tags
```bash
# List all tags in alphabetical/version order
git tag -l

# View full tag metadata, release notes, and target commit diff
git show v1.0.0-redis-l2-cache
```

### Push Tags to Remote (`origin`)
By default, `git push` does **not** upload tags. Push them explicitly:
```bash
# Push a single specific tag
git push origin v1.0.0-redis-l2-cache

# Or push all local tags at once
git push origin --tags
```

### Delete or Move a Tag (If You Made a Typo)
```bash
# 1. Delete tag locally
git tag -d v1.0.0-redis-l2-cache

# 2. Delete tag on remote (if already pushed)
git push origin --delete v1.0.0-redis-l2-cache

# 3. Re-create the corrected tag
git tag -a v1.0.0-redis-l2-cache -m "Corrected milestone message"
```

---

## 5. Instructions for AI Coding Agents

When assisting with milestones in this repository:
1. Never create a Git tag on broken or untested code—verify the build and benchmark results first.
2. Always use annotated tags (`git tag -a`) containing a concise summary of **what was achieved** and **what the next planned iteration is**.
3. Suggest creating a tag at the end of major architectural milestones before starting the next feature branch.
