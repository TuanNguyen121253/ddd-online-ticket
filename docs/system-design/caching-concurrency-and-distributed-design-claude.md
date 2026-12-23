# System design: caching, concurrency and scaling in an online ticket system

**Milestone:** `v1-redis-cache`

This explains which problem each tool solves, what it costs and how to check it. Items marked **Tested** have results in the benchmark report. **In stack** means the tool is listed in the environment. **Proposed** means a next step. No source code was reviewed for this document.

## 1. Where the system is now

```mermaid
flowchart LR
    V[Vegeta] --> T[Tomcat threads] --> A[Spring Boot, DDD layers]
    A -->|cached endpoint| R[(Redis)]
    A -->|no-cache endpoint| H[HikariCP] --> M[(MySQL)]
    P[Prometheus] -->|scrapes| A
    P -->|via exporters| M
    G[Grafana] --> P
```

Result on one 12-core laptop: the cached read handled 10,000 RPS without errors. The direct database read handled 2,000 RPS.

## 2. Why use a cache

Ticket details are read far more often than they change, especially when a sale opens. A cache stores the prepared answer, so most requests skip the database. That leaves database capacity for orders.

**Cache-aside**, the usual pattern:

```mermaid
flowchart TD
    Q[Read ticket] --> C{In Redis?}
    C -->|Yes| Ret[Return it]
    C -->|No| L[One request takes a lock]
    L --> D[Read MySQL] --> W[Write Redis with a time limit] --> Ret
```

| Risk | What happens | Common defence |
| --- | --- | --- |
| Stale data | The cache shows old stock or price | Delete the key after the database commit; set a time limit (TTL) |
| Stampede | A hot key expires and many requests hit MySQL | Let one request reload it; others wait or get the old value |
| Missing IDs | Requests for unknown tickets always reach MySQL | Cache "not found" briefly |
| Many keys expire together | Sudden database spike | Vary the TTL randomly |
| Redis fails | All reads fall on MySQL | Short timeouts, circuit breaker, limit database fallback |

**Rule:** the cache may show availability, but MySQL decides whether a ticket is sold.

## 3. Concurrency: many requests on one machine

| Part | Role | Trade-off | Watch | Status |
| --- | --- | --- | --- | --- |
| Tomcat thread pool (200) | Handles requests at the same time | More threads use more memory and CPU switching | Busy threads | In stack |
| HikariCP (20 configured) | Reuses database connections | A bigger pool can overload MySQL | Pending, acquire time | In stack |
| JVM garbage collector | Frees memory automatically | Pauses add latency | `gc.log` | In stack |
| Virtual threads (Java 21) | Cheap threads for waiting work | Do not add CPU or database capacity; test for pinning | p99, throughput | Proposed |
| Timeouts and rate limits | Stop queues growing without limit | Some requests are rejected | 429 and 503 counts | Proposed |

**Little's law:** requests in progress = arrival rate × time per request. At 10,000 RPS and 1 ms, that is 10. If time rises to 1 s, it is 10,000, far more than 200 threads. This is why a slowdown can turn into a collapse.

## 4. Concurrency: correct orders (Proposed to verify)

Speed does not matter if 100 tickets are sold to 101 people.

| Method | How it works | Good for | Cost |
| --- | --- | --- | --- |
| Conditional update | `UPDATE ... SET stock = stock - 1 WHERE id = ? AND stock >= 1` | Simple and safe; start here | Row lock contention on hot tickets |
| Optimistic lock | Version column, retry on conflict | Rare conflicts | Many retries in a rush |
| Distributed lock (Redisson) | One instance at a time works on a ticket | Coordinating several instances | Lease expiry and failure cases to handle |
| Redis Lua script | Atomically reduces stock in Redis first | Very high demand | Must reconcile with MySQL |

Also needed: an **idempotency key**, so a retried request does not create a second order.

**Test:** send 10,000 purchase attempts for 100 tickets. Exactly 100 must succeed.

## 5. Distributed improvement (Proposed)

```mermaid
flowchart LR
    U[Users] --> LB[Load balancer]
    LB --> A1[App 1 + local cache]
    LB --> A2[App 2 + local cache]
    A1 --> R[(Redis)]
    A2 --> R
    A1 --> Q[[Order queue]]
    A2 --> Q
    Q --> W[Order workers] --> M[(MySQL primary)]
    M --> RR[(Read replica)]
```

| Step | Solves | New problem it brings |
| --- | --- | --- |
| Local cache (Caffeine) | Network trip to Redis for hot keys | Copies can differ between instances |
| Several app instances + Nginx | One process as the limit and single failure point | No state may live only in one instance |
| Message queue (Kafka or RabbitMQ) | Bursts of orders | Delayed results, duplicate delivery, failed messages |
| Outbox pattern | Database saved but message lost | Extra table and publisher |
| Redis replication and Sentinel or Cluster | Redis as a single failure point | Locks and writes can be lost on failover |
| MySQL read replicas | Heavy read load | Replica lag |
| Partitioning or sharding | Write load beyond one server | Complex queries and transactions; do this last |

Adding instances on the same laptop shares the same 12 cores. Use more machines to measure real scaling.

## 6. Observability: how you know it helped

| Tool | Answers | Status |
| --- | --- | --- |
| Vegeta | What does the client experience at a given rate? | Tested |
| Actuator and Micrometer | What is happening inside the app? | In stack |
| Prometheus | How did metrics change over time? | In stack |
| Grafana | Where is the unusual pattern? | In stack |
| node_exporter | Is the machine out of CPU, memory or disk? | In stack |
| mysqld_exporter | Is MySQL busy or locked? | In stack |
| Redis exporter | Hit ratio, evictions, command rate | Proposed |
| GC log, thread dump, Java Flight Recorder | Why is Java slow? | Proposed |
| Tracing (OpenTelemetry) | Which step of one request is slow? | Proposed |

## 7. Roadmap and tags

| Tag | Change | Question to answer |
| --- | --- | --- |
| `v1-redis-cache` | Redis read cache | How much does caching help reads? |
| `v2-observability` | Separate Actuator port, GC log, Redis metrics | What actually fails under overload? |
| `v3-overload-protection` | Timeouts and load shedding | Does it stay healthy past its limit? |
| `v4-local-cache` | Two-level cache with invalidation | Does it help hot keys? |
| `v5-safe-ordering` | Atomic stock update, idempotency | Is overselling impossible? |
| `v6-order-queue` | Asynchronous orders | Can it absorb a sale opening? |
| `v7-multi-instance` | Load balancer and several instances | Does capacity grow with machines? |

For every tag: state the expected gain, change one thing, run the same test, record the result, then keep or revert.
