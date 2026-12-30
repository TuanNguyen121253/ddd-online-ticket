# Ticket detail load tests

Run these commands from the repository root against a local test instance.
Follow the [startup guide](../README.md) and [tool installation guide](../docs/05-performance-testing/load-testing-installation-setup.md) first.
Confirm that `curl -fsS http://localhost:1122/ticket/1/detail/1` returns the expected ticket.

## Vegeta at a fixed request rate

The [Bash wrapper](claude-vegeta-load-test.sh) requires Vegeta and jq.
Check that `vegeta attack -help` lists `-max-workers`. The wrapper passes
this flag during warm-up and measurement.

Start with a short run against the versioned endpoint.

```bash
LIVE=0 WARMUP=5s WARMUP_RATE=10 REST=1 RATES=50 RUNS=1 DURATION=10s \
URL=http://localhost:1122/ticket/1/detail/1 \
bash performance-tests/claude-vegeta-load-test.sh
```

Each invocation creates `performance-tests/reports/YYYYMMDD-HHMMSS/`.
For the example, open `rps50-run1.txt` for statistics or
`rps50-run1.html` for the latency graph. Keep the raw `.bin` file for later analysis.

## Compare the four benchmark routes

**Isolate the Redis data for each test series.** The versioned endpoint
stores a `TicketDetailCache` wrapper. The cached benchmark routes store
a plain `TicketDetail` at the same `PRO_TICKET:ITEM:{id}` key. Switching
between them with existing data can cause deserialization errors.
Use a fresh test instance with isolated Redis data when switching formats.

| URL path | Read strategy |
| --- | --- |
| `/ticket/no-cache/1/detail/1` | Direct MySQL, the wrapper default |
| `/ticket/l2-cache/1/detail/1` | Redis cache-aside |
| `/ticket/distributed-lock-l2-cache/1/detail/1` | Redis with a Redisson lock on misses |
| `/ticket/l1-l2-cache/1/detail/1` | Guava ahead of locked Redis |

Change only the URL between comparable runs. After checking capacity at
lower rates, reproduce a higher-load series with the following settings.

```bash
LIVE=0 VEGETA_CPUS=12 WORKERS=12 MAX_WORKERS=2000 MAX_CONNS=2000 \
RATES="10000 12000" RUNS=3 DURATION=120s \
URL=http://localhost:1122/ticket/l2-cache/1/detail/1 \
bash performance-tests/claude-vegeta-load-test.sh
```

The default warm-up lasts 60 seconds at 500 RPS. Keep `LIVE=0` at high
rates to avoid [plotting overhead](../docs/05-performance-testing/load-generator-vegeta-plot-bottleneck-guide.md).
For live charts at lower rates, `LIVE=1` requires jaggr and jplot.

## k6 ramps

Both scripts request `/ticket/1/detail/1`. Run one at a time.

```bash
# Ramp to 1,000 concurrent virtual users
k6 run performance-tests/gemini-k6-ticket-ramp-vus.js

# Ramp to 2,500 scheduled iterations per second
k6 run performance-tests/gemini-k6-ticket-ramp-rps.js
```

## Interpret the results

Compare requested rate, achieved throughput, HTTP failures and p95/p99
latency across repeats. Check k6 dropped iterations and generator CPU
before attributing a shortfall to the server. Compare cache counters
with MySQL queries and HikariCP activity in [Grafana](../docs/04-devops-observability/grafana-dashboard-setup.md).

For a cold-cache experiment, start with an empty test cache and a fresh
JVM, then run Vegeta directly so the wrapper's warm-up cannot populate
the key. Avoid flushing shared Redis databases.

```bash
echo 'GET http://localhost:1122/ticket/l1-l2-cache/1/detail/1' | \
  vegeta attack -rate=100 -duration=5s | vegeta report
```

See the [testing methodology](../docs/05-performance-testing/load-testing-methodology.md)
and [historical reports](../docs/README.md) for comparison.
