# `v1.2.0` Benchmark Report — Guava L1 + Redis L2 + Redisson Lock (`15k–25k RPS`)

**Test Date:** `2026-12-26` (`20:35:04` – `20:59:43`, `PID 22954`)  
**Target Endpoint:** `GET /ticket/l1-l2-cache/1/detail/1` (`flow=l1`)  
**Runtime Mode:** Java `21.0.13.1`, Spring Boot `3.3.5` with **Java Virtual Threads enabled** (`tomcat(peakBusy=0/0)`), Guava L1 (`maximumSize=1000`, `expireAfterWrite=10m`, `concurrencyLevel=12`) + Redis L2 + Redisson Lock.  
**Command:**
```bash
VEGETA_CPUS=12 WORKERS=12 MAX_CONNS=2000 \
RATES="15000 20000 25000" RUNS=3 DURATION=120s \
URL=http://localhost:1122/ticket/l1-l2-cache/1/detail/1 \
./performance-tests/claude-vegeta-load-test.sh
```

---

## 1. Executive Summary

* **100.00% Success Across All 9 Runs (`21,374,617` total requests served):** Zero HTTP `5xx`, zero `503` lock timeouts, and zero `Broken pipe` errors across `15,000`, `20,000`, and `25,000 RPS` [0.1.21].
* **2×–2.5× Capacity Breakthrough vs. `v1.0` / `v1.1`:**
  * **`15,000 RPS`:** Sustained `15,000.1 RPS` across all 3 runs with **`0.34–0.36 ms` `p50`** (`2.41–7.18 ms` `p95`), down from collapsing at `15,000 RPS` on `v1.0`/`v1.1`.
  * **`20,000 RPS`:** Sustained **`20,000.0 RPS`** across all 3 runs with **`0.73–0.74 ms` `p50`** (`43.3–62.9 ms` `p95`, `102.6–114.6 ms` `p99`).
  * **`25,000 RPS`:** Achieved **`24,006 – 24,561 RPS`** (`96%–98.2%` of target arrival rate) with `100%` HTTP `200` success (`48.2–56.6 ms` `p50`, `146.1–151.0 ms` `p99`), bounded strictly by single-host CPU saturation (`systemCpu=99–100%`) and Vegeta's `MAX_CONNS=2000` cap [0.1.21].
* **L1 Hit Rate & In-Memory Speed:** Guava L1 served **`99.99%`–`100.00%`** of all requests (`21,373,238` hits vs. `1,379` misses) at an average lookup time of **`0.001 ms` (`1 microsecond`)** [0.1.21].

---

## 2. Vegeta Results Table (`summary.csv`)

| Target RPS | Run | Start Time | Success % | Effective Throughput (RPS) | p50 Latency (ms) | p95 Latency (ms) | p99 Latency (ms) | Max Latency (ms) | Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `15,000` | `1` | `20:35:04` | `100.00%` | `15,000.11` | `0.36 ms` | `2.41 ms` | `13.75 ms` | `213.48 ms` | **PASS (SLA Optimal)** |
| `15,000` | `2` | `20:37:48` | `100.00%` | `15,000.12` | `0.35 ms` | `7.18 ms` | `73.15 ms` | `303.91 ms` | **PASS** |
| `15,000` | `3` | `20:40:33` | `100.00%` | `15,000.07` | `0.34 ms` | `4.30 ms` | `71.31 ms` | `365.55 ms` | **PASS** |
| `20,000` | `1` | `20:43:19` | `100.00%` | `19,999.84` | `0.73 ms` | `46.02 ms` | `102.57 ms` | `412.74 ms` | **PASS** |
| `20,000` | `2` | `20:46:09` | `100.00%` | `19,999.85` | `0.74 ms` | `62.91 ms` | `114.61 ms` | `456.61 ms` | **PASS** |
| `20,000` | `3` | `20:49:00` | `100.00%` | `19,999.92` | `0.73 ms` | `43.31 ms` | `108.70 ms` | `332.05 ms` | **PASS** |
| `25,000` | `1` | `20:51:50` | `100.00%` | `24,006.47` | `48.22 ms` | `115.28 ms` | `147.30 ms` | `385.08 ms` | **PASS (Single-Host CPU Ceiling)** |
| `25,000` | `2` | `20:54:46` | `100.00%` | `24,278.62` | `56.61 ms` | `117.70 ms` | `151.01 ms` | `311.85 ms` | **PASS (Single-Host CPU Ceiling)** |
| `25,000` | `3` | `20:57:42` | `100.00%` | `24,560.73` | `56.50 ms` | `116.03 ms` | `146.08 ms` | `322.42 ms` | **PASS (Single-Host CPU Ceiling)** |

---

## 3. Version Progression Comparison (`v1.0` ➔ `v1.1` ➔ `v1.2`)

| Version & Strategy | Endpoint | Max Clean Sustained RPS (`p50 < 1ms`) | `15,000 RPS` Behavior | `20,000 RPS` Behavior | `25,000 RPS` Behavior |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`v1.0.0`** *(Redis L2 Only, `200` threads)* | `/ticket/l2-cache/...` | `12,000 RPS` | Unstable (Run 1 collapsed to `4k–6.5k`) | Collapsed at `18k` (`8,192` conns full) | Not reachable |
| **`v1.1.0`** *(Locked L2, `10` threads)* | `/ticket/distributed-lock-l2-cache/...` | `10,000 RPS` | Collapsed (`1.8k–2.2k RPS`, `80s+` max) | Not reachable | Not reachable |
| **`v1.2.0`** *(Guava L1 + Locked L2 + Virtual Threads)* | `/ticket/l1-l2-cache/...` | **`20,000 RPS`** (`0.73 ms` `p50`) | **100% PASS (`0.35 ms` `p50`)** | **100% PASS (`0.73 ms` `p50`)** | **100% PASS (`24.3k RPS`, `56 ms` `p50`)** |

---

## 4. Deep-Dive Telemetry Insights (`PID 22954` Console Log)

1. **Java Virtual Threads Confirmed Active:**
   * `RuntimePoolMonitor` reported `tomcat(peakBusy=0/0 peakQueue=0 peakConns=...)` across every second [0.1.21], confirming Spring Boot replaced Tomcat's `ThreadPoolExecutor` with `VirtualThreadExecutor` (`spring.threads.virtual.enabled: true`).
   * Concurrent connections scaled smoothly up to `peakConns=2000–2050` (`openFiles=2300`, well below `maxOpenFiles=524288`) without queueing or `Broken pipe` errors [0.1.21].
2. **Exact 10-Minute Guava L1 TTL Expiry Captured Live (`20:43:35` & `20:53:35`):**
   * Look at the exact timestamps when `evictions` incremented and `l1Miss` jumped [0.1.21]:
     * **`20:43:35` (`20,000 RPS` Run 1):** `evictions` jumped from `0` to `1`, `l1Miss` jumped by `132` (`173 -> 305`), `redisHit` jumped by `132` (`avgMs=4.36 ms` in `[Live]`), and `dbGet` remained **`0`** [0.1.21].
     * **`20:53:35` (`25,000 RPS` Run 1 — exactly 10 minutes later!):** `evictions` jumped from `1` to `2`, `l1Miss` jumped by `1,074` (`305 -> 1,379`), `redisHit` jumped by `1,074` (`avgMs=3.98 ms` in `[Live]`), and `dbGet` remained **`0`** [0.1.21].
   * **Architectural Validation:** When Guava's 10-minute `expireAfterWrite` expired under `20k–25k RPS`, all `132`–`1,074` concurrent requests fell through to **Redis L2** and were served in `~4 ms` without acquiring Redisson `RLock` (`lock attempts=0`) or hitting MySQL (`dbGet=0`) [0.1.21].
3. **Why `25,000 RPS` Capped at `~24.3k RPS` with `56 ms` `p50`:**
   * During all three `25,000 RPS` runs, `jvm(cpu=55–66%)` and `systemCpu=99–100%` while `peakConns` stayed pinned at **`2000–2008`** (`MAX_CONNS=2000`) [0.1.21].
   * Because both Vegeta (`12` workers) and Spring Boot (`12` virtual-thread carrier threads) shared the same 12-CPU host at `100%` CPU, all `2,000` Vegeta connections were continuously busy (`2,000 conns / 0.08s = ~24,500 RPS`), shifting `p50` from `0.73 ms` (`20k RPS`) to `56 ms` (`25k RPS`) while still maintaining **100% HTTP `200` success** [0.1.21].
4. **Healthy JVM Heap & Zero Database Load:**
   * Heap cycled cleanly between `154 MB` and `750 MB` with fast G1GC pauses (`2–36 ms`, `0` Full GCs) [0.1.21].
   * `hikari(peakActive=0 peakWaiting=0 timeouts=0)` and `dbGet count=0` throughout the entire 25-minute benchmark [0.1.21].

---

## 5. Operational Note: Why `app.log` Was Not Recreated After Deletion

* On Linux, when you delete (`rm app.log`) a log file while the Java process (`PID 22954`) is still running, **Logback keeps writing to the deleted file descriptor (inode)**—it does not create a new `app.log` until the application restarts.
* **Fix:** Always **stop Spring Boot first** (or run `: > app.log` to truncate it in place without unlinking the file) before starting a new test run.
