# Load Testing Methodology (`ddd-online-ticket`)

**Audience:** Developers, Performance Engineers & AI Coding Agents  
This guide covers Vegeta fixed-rate tests and JMeter stock deduction tests.
Use the [Vegeta wrapper](../../performance-tests/vegeta/claude-vegeta-load-test.sh)
and compare its output with `RuntimePoolMonitor` logs and Grafana.
**Goal:** Produce repeatable, SLA-accurate throughput and tail-latency (`p50`, `p95`, `p99`, `max`) benchmarks without load-generator saturation or coordinated omission.

---

## 1. Load Generation Model: Why Vegeta (Open-Loop) Over `wrk` (Closed-Loop)

This project standardizes on **Vegeta (`v12.13.0`)** as its primary benchmark tool rather than `wrk`.

| Attribute | `vegeta` (`vegeta attack -rate=...`) | `wrk` (`wrk -t12 -c2000 -d2m`) |
| :--- | :--- | :--- |
| **Traffic Model** | **Open-Loop** (fixed arrival rate in RPS, variable concurrency) | **Closed-Loop** (fixed connections, variable RPS) |
| **Behavior Under Slowdown** | Continues sending at the target RPS regardless of server response time, opening additional workers/connections | Self-throttles: waits for slow replies on its `2,000` connections before sending new requests |
| **Coordinated Omission** | **Avoided** — measures true queueing delay experienced by incoming users | **Present** — hides queue wait times when the server slows down |
| **Primary Use Case** | SLA latency verification (`p50`/`p95`/`p99`), capacity cliff detection, and cascading failure testing | Raw single-host throughput ceiling checks (e.g., ultra-fast L1 cache reads) |

---

## 2. Standard Test Lifecycle (`claude-vegeta-load-test.sh`)

Every benchmark executed by `bash performance-tests/vegeta/claude-vegeta-load-test.sh` follows a four-stage repeatable lifecycle:

1. **OS File Descriptor Raise (`ulimit -n 65535`):**
   * Raises the soft file descriptor limit for the shell and Vegeta child processes (`NOFILE=65535`) so high-rate socket bursts do not fail with `too many open files`.
   * *Note:* This applies only to the script process; verify `[Config-JVM] ... maxOpenFiles=524288` in `app.log` to confirm the Spring Boot JVM also has sufficient descriptors.
2. **Unmeasured Warm-Up (`WARMUP=60s` at `WARMUP_RATE=500` RPS):**
   * Runs `500 RPS` for `60 seconds` (`30,000` requests) before measured runs begin so the JVM JIT compiler, Tomcat threads, HikariCP pool, and Redis connections reach steady state. Output is saved to `warmup.txt` and excluded from `summary.csv`.
3. **Inter-Run Cool-Down (`REST=30` seconds):**
   * Pauses `30 seconds` before every measured run (`run 1..RUNS`) so JVM Garbage Collection, ephemeral TCP sockets (`TIME_WAIT`), and host CPU stabilize.
4. **Measured Fixed-Rate Attacks (`RATES`, `RUNS=3`, `DURATION=120s`):**
   * Executes `RUNS` independent `120-second` constant-rate attacks per target rate, saving raw binary traces (`rps{rate}-run{run}.bin`), human-readable summaries (`*.txt`), interactive latency plots (`*.html`), and a consolidated `summary.csv` (`url,rps,run,start,success_pct,throughput,p50_ms,p95_ms,p99_ms,max_ms`).

---

## 3. Script Parameters & Single-Host Guardrails

### 3.1 Supported Environment Variables

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `URL` | `http://localhost:1122/ticket/no-cache/1/detail/1` | Target endpoint under test |
| `RATES` | `"500 1000 1500 2000"` | Space-separated list of target RPS tiers |
| `RUNS` | `3` | Number of repeated runs per RPS tier |
| `DURATION` | `120s` | Duration of each measured run |
| `WARMUP` | `60s` | Duration of initial unmeasured warm-up |
| `WARMUP_RATE` | `500` | Request rate during warm-up |
| `REST` | `30` | Cool-down sleep in seconds before each run |
| `LIVE` | `0` | `1` enables real-time `jaggr` + `jplot` terminal charts; `0` writes directly to `.bin` |
| `VEGETA_CPUS` | `12` | `GOMAXPROCS` cap on OS threads/CPU cores used by Vegeta's Go runtime |
| `WORKERS` | `12` | Initial Vegeta worker goroutines (`-workers`) |
| `MAX_WORKERS` | `2000` | Upper cap on concurrent Vegeta goroutines (`-max-workers`) |
| `MAX_CONNS` | `2000` | Max open idle TCP connections per target host (`-connections`) |

### 3.2 Mandatory Single-Host Rules (`LIVE=0` & Worker Caps)
* **Always set `LIVE=0` for `RATES >= 9000`:** Running `LIVE=1` (`jq` + `jaggr` + `jplot`) at `>= 9,000 RPS` on the same machine as Spring Boot and Docker saturates CPU (`Node Exporter` load > `200%`) and invalidates latency results. Reserve `LIVE=1` strictly for `RATES <= 8000`.
* **Cap Vegeta Workers (`-max-workers=2000`) for High-RPS / Virtual-Thread Runs:** By default, Vegeta's `-max-workers` is unbounded; if the server stalls momentarily, Vegeta spawns `8,192+` concurrent connections and saturates Tomcat's `maxConnections` ceiling. Capping `VEGETA_CPUS=12`, `WORKERS=12`, and `MAX_WORKERS=2000` prevents unbounded socket floods.

---

## 4. Pre-Test Application Checklist (`application.yml`)

Before executing high-RPS benchmarks (`>= 10,000 RPS`), verify the `[Config-*]` lines in `app.log` at Spring Boot startup:

1. **Worker Concurrency:**
   * Platform threads: `server.tomcat.threads.max: 200` (never `10` for `>= 10k RPS`), `server.tomcat.max-connections: 20000`, `server.tomcat.accept-count: 1000`.
   * Virtual threads (Java 21): `spring.threads.virtual.enabled: true` (add `-Djdk.tracePinnedThreads=short` to IntelliJ VM options to detect carrier-thread pinning).
2. **Disable Per-Request Console/Serialization Overhead:**
   * `spring.jpa.show-sql: false` (prevents SQL stdout/file I/O contention on cache misses).
   * `spring.jackson.serialization.indent-output: false` (eliminates pretty-print JSON CPU and byte overhead).
3. **Metrics Enabled:**
   * `server.tomcat.mbeanregistry.enabled: true` (required for `/actuator/metrics/tomcat.threads.*` and Prometheus scraping).
   * `logging.file.name: app.log` (writes runtime telemetry to the repository root working directory).

---

## 5. Standard Execution Commands

### Baseline & Distributed-Lock High-RPS Benchmark
```bash
LIVE=0 RATES="10000 12000 15000" RUNS=3 DURATION=120s \
URL=http://localhost:1122/ticket/distributed-lock-l2-cache/1/detail/1 \
bash performance-tests/vegeta/claude-vegeta-load-test.sh
```

### Bounded-Worker High-RPS Benchmark (Recommended for `>= 15k RPS` & Virtual Threads)
```bash
LIVE=0 VEGETA_CPUS=12 WORKERS=12 MAX_WORKERS=2000 MAX_CONNS=2000 \
RATES="15000 20000 25000" RUNS=3 DURATION=120s \
URL=http://localhost:1122/ticket/l1-l2-cache/1/detail/1 \
bash performance-tests/vegeta/claude-vegeta-load-test.sh
```

---

## 6. Post-Test Correlation & Failure Classification

Correlate timestamps (`start` column in `summary.csv`) against `app.log` (`[Live]`, `[Alert]`, `[Cache]`) and Grafana (`http://localhost:3000`, Dashboard `19004`):

1. **HTTP `404` / `503` Verification:**
   * Vegeta counts only HTTP `2xx` responses toward `success_pct` and `throughput`. If `success_pct` is `0%`, inspect a sample record with `vegeta encode < rps10000-run1.bin | head -n 5` to check whether the server returned `404 Not Found` (wrong route) or `503 Service Unavailable` (`TicketBusyException` lock backpressure).
2. **Tomcat Thread / Queue Starvation:**
   * `[Alert] Tomcat queue reached ...` with `peakBusy` pinned at `maxThreads` and `peakConns=8192` indicates worker thread saturation; client `summary.csv` will show `p95`/`p99` jumping to `20–60s` (`context deadline exceeded`) and `app.log` may log `AsyncRequestNotUsableException: Broken pipe`.
3. **Single-Host CPU Contention:**
   * `jvm(systemCpu=98–100%)` while `jvm(cpu=6–15%)` indicates that Vegeta + Docker + Spring Boot are competing for CPU on the same host, starving JVM/Redis threads.
4. **Periodic 10-Second Latency Spikes:**
   * Brief 1–2s queue spikes every 10s correspond to Prometheus's scrape interval (`10s` in `environment/prometheus/prometheus.yml`) and minor G1GC cycles (`gcMs` in `[Live]`).

## Level 1 stock deduction JMeter plan

Use the [Level 1 JMeter plan](../../performance-tests/jmeter/plans/stock-deduction-level1.jmx)
and the [run instructions](../../performance-tests/README.md#jmeter-stock-deduction).
Run these scenarios against an isolated test database. The GET changes inventory.
Use one `ticket_item.id` and quantity `1` for all requests in a scenario.
Set `stock_available` to 1,000 before each run and read it directly from
MySQL afterward. Count `true` and `false` in the JTL’s `stockDeducted` column
for HTTP 200 samples. Count HTTP errors separately. See the [API contract](../01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code).

| Threads | Loops per thread | Expected true | Expected false | Final stock |
| --- | --- | --- | --- | --- |
| 200 | 2 | 400 | 0 | 600 |
| 200 | 3 | 600 | 0 | 400 |
| 200 | 6 | 1,000 | 200 | 0 |

The table assumes every request completes and no database error occurs.
Use a short ramp-up for the same-item contention test. Compare p95 and p99
latency with MySQL row-lock waits, connection-pool metrics and application
logs. The boolean response alone cannot identify a database failure.

For the retry check, send the same logical purchase twice with enough
stock. The existing endpoint can reduce stock from 1,000 to 998. Once
idempotency is implemented, replay the same key sequentially and
concurrently. Expect the same outcome and stock of 999. As a control,
send two distinct keys and expect stock of 998.
