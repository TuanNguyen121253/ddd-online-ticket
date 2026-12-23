# Benchmark: Redis cache vs direct MySQL read (ticket detail)

**Test date:** 2026-12-22
**Suggested milestone tag:** `v1-redis-cache`

## Verdict

| | Redis cache (`/l2-cache/`) | Direct MySQL (`/no-cache/`) |
| --- | --- | --- |
| Highest rate with 100% success in all 3 runs | **10,000 RPS** | **2,000 RPS** |
| First rate with failures | 12,000 RPS (1 of 3 runs) | 4,000 RPS (all runs) |
| Breaking point lies between | 10,000 and 12,000 RPS | 2,000 and 4,000 RPS |

- On this machine the cached endpoint handles **about 2.5 to 6 times** the request rate. The exact factor is unknown until both breaking points are narrowed.
- With a p99 target of 100 ms, the cache passes at 8,000 RPS (median 48 ms). At 10,000 RPS it is just over (110 ms).
- Without the cache, p99 is already 114 ms at 2,000 RPS.

> **Column assumption.** The result header names 3 latency columns, but each row has 4. This report reads them as **p50, p95, p99, max**. Confirm with one Vegeta `.txt` report and fix the script header.

## Environment

| Item | Value |
| --- | --- |
| Machine | Lenovo ThinkPad T14s Gen 2, 12 cores, 13 GiB RAM (4.7 GiB available), 4 GiB swap |
| OS | Ubuntu 26.04 LTS, kernel 7.x |
| Application | Java 21.0.13.1, Spring Boot 3.x (`ddd-online-ticket`), port 1122 |
| Limits | Tomcat max threads 200, HikariCP pool 20 (see the pool note below) |
| Heap | Initial 224 MB, max 3,572 MB |
| Data stores | `mysql:8.0`, `redis:8.12.1` (both Docker) |
| Observability | Prometheus 3.16.0, Grafana 13.3.2, node_exporter 1.13.1, mysqld_exporter 0.21.0 |
| Load tool | Vegeta 12.13.0, native, same machine over loopback |
| Data | One ticket ID: best case for the cache |

MySQL 8.0 reached end of life in April 2026. Plan a move to 8.4 LTS, then rerun this baseline.

## Results

Each value is the median of 3 runs of 120 s.

### Redis cache

| RPS | Success (worst run) | Successful RPS | p50 | p95 | p99 | Max | Result |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 8,000 | 100% (100%) | 8,000 | 0.53 ms | 2.8 ms | 48 ms | 226 ms | Pass |
| 10,000 | 100% (100%) | 10,000 | 0.62 ms | 8.8 ms | 110 ms | 295 ms | No errors, p99 slightly high |
| 12,000 | 100% (90.6%) | 11,999 | 1.04 ms | 81 ms | 150 ms | 341 ms | Unstable: run 3 collapsed |
| 15,000 | 74.9% (73.6%) | 2,046 | 6.8 s | 39 s | 51 s | 82 s | Collapse |

The medians at 12,000 RPS hide run 3: p50 5.1 s, p99 29 s.

### Direct MySQL

| RPS | Success (worst run) | Successful RPS | p50 | p95 | p99 | Max | Result |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2,000 | 100% (100%) | 2,000 | 1.60 ms | 34 ms | 114 ms | 182 ms | No errors, p99 high |
| 4,000 | 21.0% (19.2%) | 485 | 30 s | 60 s | 85 s | 121 s | Collapse |
| 6,000 | 20.8% (19.6%) | 381 | 30 s | 60 s | 84 s | 116 s | Collapse |

```mermaid
xychart-beta
    title "Redis cache: worst-run success (%)"
    x-axis "Requested RPS" [8000, 10000, 12000, 15000]
    y-axis "Success %" 0 --> 100
    bar [100, 100, 90.6, 73.6]
```

```mermaid
xychart-beta
    title "Direct MySQL: worst-run success (%)"
    x-axis "Requested RPS" [2000, 4000, 6000]
    y-axis "Success %" 0 --> 100
    bar [100, 19.2, 19.6]
```

## Why the cache does better

| Per request | Redis cache hit | Direct MySQL |
| --- | --- | --- |
| Database connection | Not needed | Borrowed from HikariCP |
| Work in the data store | One key lookup | Parse, plan and execute SQL |
| Work in Java | Deserialize a stored value | Read result set, build objects (more with JPA) |
| Time shared resources are held | Short | Longer |

MySQL probably served this single row from memory too. The gain comes mainly from doing less work, not from avoiding the disk. Less work per request means fewer requests in progress, so queues form at a higher rate.

The overhead of each path has not been profiled, so this explanation is reasoned, not measured.

## How overload looked

- **It is a collapse, not a gentle slowdown.** Successful throughput fell far below what lower rates achieved.
- **The p50 of 30 s matches timeouts.** 30 s is Vegeta's default request timeout. It is also HikariCP's default connection timeout, so check the error list to see which fired.
- **Latencies of 80 to 120 s exceed Vegeta's timeout.** This suggests the load generator was starved too. It may not have sent the requested rate.

### The HikariCP graphs

Observed: active connections 0 to 9, many idle, system load 200% to 500%, and gaps of 1 to 3 minutes in the connection graph, 6 times.

- **The gaps probably match the 6 overload runs** (3 at 4,000 and 3 at 6,000 RPS). Prometheus likely could not scrape the app, which answers scrapes on the same busy server. Check whether `up` was 0.
- **So the visible values say little about overload.** They were likely recorded between runs or when load eased. They do not prove the pool was free.
- **System load of 500%**, if this is load divided by cores, means about 60 tasks competing for 12 cores.
- **Pool size is unclear.** 29 idle connections cannot fit in a pool of 20. Check `hikaricp_connections_max`, and whether the panel adds up two pools or instances.

**Cause of the collapse: not yet identified.** Candidates: CPU saturation, memory pressure and swapping, Tomcat threads or connections exhausted, database connection timeouts, and the load generator itself.

## Limits of this test

- Vegeta, the app, MySQL, Redis and monitoring share one machine.
- One ticket ID gives a near-perfect hit ratio. Hit ratio was not measured.
- Runs followed each other without restarts, so an earlier overload may affect later runs.
- Only read requests were tested. Nothing here covers ordering or overselling.

## Next improvements, in order

| # | Change | Why | Proof it worked |
| --- | --- | --- | --- |
| 1 | Move Actuator to its own port (`management.server.port`) | Keep metrics visible under load | No gaps in graphs |
| 2 | Restart between test sets; save error list, `gc.log`, `vmstat 1`, thread dump | Find the real cause | A named bottleneck with evidence |
| 3 | Run Vegeta on a second machine | Separate client limits from server limits | Full requested rate is sent |
| 4 | Fix heap (`-Xms1g -Xmx1g`) | Avoid heap resizing under load | Lower p99 spread |
| 5 | Narrow the limits: cache at 10,500 to 11,500; MySQL at 2,500 to 3,500 | Accurate comparison | Breaking points within 500 RPS |
| 6 | Add a local cache in front of Redis | Fewer network calls for hot tickets | Lower Redis commands per second, lower p99 |
| 7 | Add load shedding (rate limit, short timeouts) | Fail fast instead of collapsing | Throughput stays level past the limit |
| 8 | Run several instances behind a load balancer, on more hardware | Scale out | Capacity grows with instances |

After a collapse, these counters keep their totals even if graphs have gaps: `hikaricp_connections_timeout_total` and `jvm_gc_pause_seconds_sum` (both reset if the app restarts).

## Milestone

```bash
git add docs/
git commit -m "docs: benchmark Redis cache vs direct MySQL read"
git tag -a v1-redis-cache -m "Redis cache: 10k RPS with no errors; direct MySQL: 2k RPS"
```

## Raw data

Latency in milliseconds. Header corrected to the assumption above.

```csv
url,rps,run,start,success_pct,throughput,p50_ms,p95_ms,p99_ms,max_ms
l2-cache,8000,1,2026-12-22 19:24:03,100,7999.949166123012,0.55021,73.505594,263.425451,505.8903
l2-cache,8000,2,2026-12-22 19:26:41,100,7999.9480944160405,0.520333,2.755461,48.456331,105.995936
l2-cache,8000,3,2026-12-22 19:29:18,100,7999.976636068234,0.52489,2.145225,15.894741,226.073509
l2-cache,10000,1,2026-12-22 19:31:56,100,9999.928829339864,0.623074,8.679511,65.742121,212.87004
l2-cache,10000,2,2026-12-22 19:34:35,100,9999.930672506192,0.614749,8.78413,110.264826,294.623699
l2-cache,10000,3,2026-12-22 19:37:14,100,9999.947005280846,0.624979,16.005672,217.413621,456.10563
l2-cache,12000,1,2026-12-22 19:39:53,100,11999.474362117486,0.945744,56.876863,115.429292,173.097876
l2-cache,12000,2,2026-12-22 19:42:34,100,11999.972137280789,1.035717,80.947729,150.208686,341.212923
l2-cache,12000,3,2026-12-22 19:45:15,90.61169660896631,2762.7568656941057,5113.84804,21073.246374,29187.664294,63730.240944
l2-cache,15000,1,2026-12-22 19:48:19,74.91789114009809,2047.235101527702,6758.975806,42275.565845,50920.948595,83297.246141
l2-cache,15000,2,2026-12-22 19:51:21,73.6016583174987,1982.950562646738,6891.214595,39107.516079,53682.217625,82355.18651
l2-cache,15000,3,2026-12-22 19:54:25,76.00677339138153,2046.1661321726178,6606.391679,35394.992484,46871.568277,76636.881136
no-cache,2000,1,2026-12-22 19:59:43,100,1999.9856912523708,1.708062,165.489203,315.353921,492.899787
no-cache,2000,2,2026-12-22 20:02:15,100,1999.992035581716,1.600523,33.561642,114.00365,182.377984
no-cache,2000,3,2026-12-22 20:04:47,100,1999.9936482701723,1.565077,23.94169,78.995073,115.967842
no-cache,4000,1,2026-12-22 20:07:18,19.15167532348593,485.02120284783746,30009.088102,60027.212025,84912.566605,120525.827833
no-cache,4000,2,2026-12-22 20:10:22,21.01279080341548,444.84342021737734,30043.128696,60164.801163,86183.834434,120673.77535
no-cache,4000,3,2026-12-22 20:13:24,29.79436250876989,529.8364176984569,29259.457877,59781.867094,82914.024892,106393.135076
no-cache,6000,1,2026-12-22 20:16:26,19.570558775454728,374.0676236904231,30003.718,60065.690045,84649.34326,111364.245074
no-cache,6000,2,2026-12-22 20:19:28,21.266808734973306,381.38761643967047,30000.857389,60115.183858,84115.505069,115823.454694
no-cache,6000,3,2026-12-22 20:22:30,20.82512876213167,396.091550685189,30009.455674,60015.703708,84321.988006,117368.441002
```
