# Project Roadmap (`ddd-online-ticket`)

Each milestone builds one core high-concurrency capability, verified with Vegeta benchmarks, JMeter stock tests or Grafana metrics before moving to the next.

| Version | Milestone Focus | Core Question to Answer | Done When | Status |
| :--- | :--- | :--- | :--- | :--- |
| **v1.0.0** | **Redis L2 Read Cache & Observability** | How much faster is Redis L2 than direct MySQL? | Benchmark proves `10k RPS` (`0.62ms p50`) vs `2k RPS` MySQL | **Measured** |
| **v1.1.0** | **L1 Local Cache + Cache Protection** | Can L1+L2 push past `15k RPS` and survive cache misses? | Guava L1 + Redisson lock + null-TTL survive `FLUSHDB` attack | **In progress**: Redisson lock built and load tested; Guava L1 and null-TTL not built |
| **v2.0.0** | **High-Concurrency Ticket Booking (Write Path)** | Can we prevent overselling under flash-sale traffic? | 10,000 concurrent booking attempts on 100 tickets sell **exactly 100** | **In progress**. [Level 1 deduction](../01-software-design/api-contract.md#5-level-1-stock-deduction-experimental-from-code) is experimental. Retry safety, full booking and concurrency verification are pending. |
| **v3.0.0** | **Async Order Processing & Resilience** | How do we decouple DB writes and shed excess load? | Kafka/RabbitMQ async queue + Resilience4j rate limiter tested | **Planned** |
