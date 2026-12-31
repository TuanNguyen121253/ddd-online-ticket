# Load testing guideline: Java, Spring Boot, DDD, MySQL, Redis

Use this to run a load test the same way every time, find which part is slow, and decide what the result means.
Thresholds marked *(rule of thumb)* are starting points. Replace them with your own targets.

## 1. The path of one request

```mermaid
flowchart LR
    A[HTTP request] --> B[Tomcat thread] --> C[Application service and domain]
    C --> D[Spring Data / JDBC] --> E[HikariCP] --> F[(MySQL InnoDB)]
    F --> G[Java objects] --> H[Jackson JSON] --> I[HTTP response]
```

A JVM garbage collection pause stops every Java step at once. It is not a step of its own.

**Tomcat or Netty?** With `spring-boot-starter-web` (Spring MVC), Tomcat handles HTTP. Netty handles HTTP if you use WebFlux. You may still see Netty threads in an MVC app, because Redis clients such as Lettuce and Redisson use Netty.

| Step | What it does | Why you need it | Sign it is the problem | How to confirm |
| --- | --- | --- | --- | --- |
| HTTP request | Arrives over a TCP connection | The entry point | Vegeta latency high, server latency low | Compare Vegeta with `http_server_requests`; check sockets and CPU |
| Tomcat thread | Takes the request and runs your code | Serves many users at once (200 max threads by default) | Busy threads near the maximum | Take a thread dump: what are they waiting for? |
| Application service | Coordinates one use case | Keeps the workflow and transaction in one place | Time inside the method is high, database time is low | Add a timer; profile |
| Domain model | Holds business rules, such as "never oversell" | Protects correctness wherever it is called from | Lock waits or retries on orders | Concurrency test; row lock metrics |
| Spring Data / JDBC | Turns method calls into SQL and rows into objects | Saves you writing mapping code | More queries per request than expected (N+1) | MySQL SELECT rate ÷ HTTP rate |
| HikariCP | Keeps open database connections for reuse | Opening a connection per request is slow | `pending` above 0, acquire time rising | Acquire and usage time |
| MySQL InnoDB buffer pool | Keeps data and index pages in memory | Memory is far faster than disk | Disk reads rising, slow queries | Hit ratio, slow query log, `EXPLAIN` |
| Jackson | Turns Java objects into JSON | Clients need a portable format | High CPU and allocation with large responses | Java Flight Recorder (JFR) profile |
| HTTP response | Sends bytes back | Completes the request | Large payloads, high network traffic | Bytes per request in the Vegeta report |

Metrics narrow down **where** the time goes. Profiles, logs and `EXPLAIN` show **why**. No default metric times your service, domain or Jackson code separately. To time a service call:

```java
// registry is an injected Micrometer MeterRegistry
return registry.timer("ticket.detail.service")
        .record(() -> repository.findById(id));
```

### Finding the slow part

```mermaid
flowchart TD
    S[p99 too high in Vegeta] --> Q1{Server-side p99 also high?}
    Q1 -->|No| A[Look before your code: thread queue, network, load generator, CPU]
    Q1 -->|Yes| Q2{GC pause at the same time?}
    Q2 -->|Yes| B[Check heap size and allocation]
    Q2 -->|No| Q3{Connection acquire time high?}
    Q3 -->|Yes| C[Check long queries, long transactions, pool size]
    Q3 -->|No| Q4{Connection usage time high?}
    Q4 -->|Yes| D[Check MySQL: query plan, locks, disk]
    Q4 -->|No| E[Profile Java code: CPU, locks, logging, other calls]
```

## 2. What each component does and what to watch

| Component | Role | Why it matters under load |
| --- | --- | --- |
| JVM | Runs your Java code, compiles hot methods, manages memory | GC pauses and warm-up change latency |
| Spring Boot | Wires the web server, data access and metrics together | Its defaults set thread and pool limits |
| HikariCP | Database connection pool (10 connections by default) | Requests queue when all are in use |
| MySQL | Source of truth | Usually the hardest part to scale, especially writes |
| Redis | Shared cache and, with Redisson, distributed locks | Takes reads off MySQL |
| Actuator and Micrometer | Publish app metrics | Without them you cannot see inside the app |
| Prometheus | Collects and stores metrics | Its scrape interval sets how fine your graphs are |
| Grafana | Draws dashboards | Displays only what Prometheus stored |
| node_exporter, mysqld_exporter, redis_exporter | Publish machine, MySQL and Redis metrics | Show whether the limit is outside Java |
| Vegeta | Sends requests at a fixed rate | Measures latency as the client sees it |

### Setup before any test

```properties
management.endpoints.web.exposure.include=health,prometheus
management.metrics.distribution.percentiles-histogram.http.server.requests=true
server.tomcat.mbeanregistry.enabled=true
```

The second line is needed for p95 and p99 panels. The third is needed for Tomcat thread metrics. Do not expose Actuator to the public internet.

```bash
java '-Xlog:gc*,safepoint:file=gc.log:time,uptime' -jar app.jar
```

```sql
SET GLOBAL slow_query_log = ON;
SET GLOBAL long_query_time = 0.1;  -- default is 10 seconds
```

Restart the app after changing `long_query_time`, so pooled connections pick up the new value.

Set the Prometheus `scrape_interval` to 5s for test runs. Even then, a 1-second stall can be hidden. Use `gc.log` and the Vegeta plot for exact timing.

### Dashboard queries

Check these against your own `/actuator/prometheus` and exporter output. Names can differ between versions.

**Application and JVM** (Grafana dashboard [19004](https://grafana.com/grafana/dashboards/19004))

| Question | PromQL | Look for |
| --- | --- | --- |
| Request rate | `sum(rate(http_server_requests_seconds_count{uri!~"/actuator.*"}[1m]))` | Matches the Vegeta rate |
| Server p99 | `histogram_quantile(0.99, sum by (le) (rate(http_server_requests_seconds_bucket{uri!~"/actuator.*"}[1m])))` | Within your target |
| Server errors | `sum(rate(http_server_requests_seconds_count{status=~"5.."}[1m]))` | 0   |
| Thread use | `tomcat_threads_busy_threads / tomcat_threads_config_max_threads` | Below 0.75 *(rule of thumb)* |
| GC time per second | `rate(jvm_gc_pause_seconds_sum[1m])` | Below 0.05 *(rule of thumb)* |
| Longest recent pause | `jvm_gc_pause_seconds_max` | Small next to your p99 target |
| Allocation rate | `rate(jvm_gc_memory_allocated_bytes_total[1m])` | Compare between versions |
| Heap | `sum by (id) (jvm_memory_used_bytes{area="heap"})` | Sawtooth; the low points should not keep climbing |
| Waiting for a connection | `hikaricp_connections_pending` | 0   |
| Acquire time (average) | `rate(hikaricp_connections_acquire_seconds_sum[1m]) / rate(hikaricp_connections_acquire_seconds_count[1m])` | Near 0 |
| Usage time (average) | `rate(hikaricp_connections_usage_seconds_sum[1m]) / rate(hikaricp_connections_usage_seconds_count[1m])` | Stable as load rises |
| Process CPU | `process_cpu_usage` | 1.0 means all cores; below 0.7 *(rule of thumb)* |
| Open files | `process_files_open_files / process_files_max_files` | Well below 1 |

**MySQL** (dashboard [7362](https://grafana.com/grafana/dashboards/7362); it is an older one, so some panels may be empty)

| Question | PromQL | Look for |
| --- | --- | --- |
| SELECTs per second | `sum(rate(mysql_global_status_commands_total{command="select"}[1m]))` | About the HTTP rate × queries per request; near 0 on cache hits |
| Queries running now | `mysql_global_status_threads_running` | Compare with CPU cores and pool size |
| Buffer pool hit ratio | `1 - rate(mysql_global_status_innodb_buffer_pool_reads[1m]) / rate(mysql_global_status_innodb_buffer_pool_read_requests[1m])` | Above 0.99 *(rule of thumb)* |
| Row lock waits | `rate(mysql_global_status_innodb_row_lock_waits[1m])` | Low; watch during orders |
| Slow queries | `increase(mysql_global_status_slow_queries[5m])` | 0   |
| Refused connections | `increase(mysql_global_status_connection_errors_total{error="max_connections"}[5m])` | 0   |

**Redis**, for cached endpoints (dashboard [763](https://grafana.com/grafana/dashboards/763), needs redis_exporter)

| Question | PromQL | Look for |
| --- | --- | --- |
| Hit ratio | `rate(redis_keyspace_hits_total[1m]) / (rate(redis_keyspace_hits_total[1m]) + rate(redis_keyspace_misses_total[1m]))` | High for hot tickets |
| Commands per second | `rate(redis_commands_processed_total[1m])` | Near 0 if a local cache answers first |
| Evictions | `increase(redis_evicted_keys_total[5m])` | 0 for hot keys |

**Machine** (dashboard 1860, Node Exporter Full)

| Question | PromQL | Look for |
| --- | --- | --- |
| CPU busy | `1 - avg(rate(node_cpu_seconds_total{mode="idle"}[1m]))` | Below 0.8 *(rule of thumb)* |
| Waiting on disk | `avg(rate(node_cpu_seconds_total{mode="iowait"}[1m]))` | Below 0.05 *(rule of thumb)* |
| Memory available | `node_memory_MemAvailable_bytes` | Not approaching 0 |
| Closing sockets | `node_sockstat_TCP_tw` | Far below about 28,000, the usual Linux port range |

## 3. Warm up first

```bash
echo "GET http://localhost:1122/ticket/no-cache/1/detail/1" \
  | vegeta attack -rate=500 -duration=60s > /dev/null
```

A freshly started app is slower than a running one:

- Java classes load and some Spring components start on first use.
- The JVM interprets code first, then compiles busy methods to fast machine code (JIT).
- Database and Redis connections may still be opening.
- MySQL, the operating system and Redis have not yet cached the data.

Without warm-up you measure start-up and normal running mixed together. Warm up again after every restart, with the same endpoint and a similar mix of IDs.

Cold-start behaviour still matters for restarts during a ticket sale. Test it separately and label it.

## 4. How much load, how long, how many times

**There is no standard RPS.** The right number comes from your expected traffic.

Example with made-up numbers: 10,000 buyers arrive in one minute and each sends 6 requests. That is 1,000 RPS on average. Allowing 3 to 5 times for bursts gives 3,000 to 5,000 RPS.

| Test | Load | Duration | Purpose |
| --- | --- | --- | --- |
| Smoke | 10 to 100 RPS | 30 to 60s | Check the script and endpoint work |
| Step (capacity) | 500, 1000, 1500, 2000, 3000, 5000, 10000 RPS | 2 to 5 min per step | Find where it stops coping |
| Expected peak | Your peak estimate | 10 to 30 min | Check you meet targets |
| Spike | Jump from low to peak | 1 to 5 min | Simulate a sale opening |
| Soak | About 70% of capacity | 1 hour or more | Find leaks and slow decline |

Stop the step test when any of these happens *(rule of thumb)*:

- errors above 0.1%
- p99 above your target (for example 100 ms for ticket detail)
- achieved throughput below 99% of the requested rate

**Run each rate at least 3 times** *(a common convention, not a formal standard)*:

1. Keep code, data, machine and settings the same.
2. Rest about 30s between runs.
3. Report the median p99 of the runs, plus the lowest and highest.
4. If runs differ by more than about 10 to 20%, run 5 times and find out why.
5. Change one thing, then repeat the whole set.

A 30s run is fine for learning. It is too short to conclude from, because rare events may appear once or not at all.

The [Vegeta wrapper](../../performance-tests/vegeta/claude-vegeta-load-test.sh) handles warm-up, repeated runs and a summary CSV. Run it from the repository root.

```bash
bash performance-tests/vegeta/claude-vegeta-load-test.sh
RATES="1000 2000" RUNS=5 DURATION=180s bash performance-tests/vegeta/claude-vegeta-load-test.sh
```

On one machine, Vegeta competes with the app and MySQL for CPU. Above a few thousand RPS, use a second machine if you can.

## 5. Report template

| Field | Value |
| --- | --- |
| Date, commit, endpoint |     |
| Machine, Java, MySQL versions |     |
| Heap, pool size, thread limit |     |
| Data size and ID mix |     |
| Cache state (cold, warm, off) |     |
| Rate, duration, number of runs |     |
| p50, p95, p99, max (median of runs) |     |
| Error rate, achieved throughput |     |
| CPU, GC pauses, pool pending, DB metrics |     |
| Cause found, with evidence |     |
| One change to try next |     |

For ordering tests, also record **tickets sold compared with stock** and **duplicate orders**. Both must be correct before latency matters.