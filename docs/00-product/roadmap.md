# Roadmap

Proposed. Each version answers one question, with evidence, before the next starts.

| Version | Build | Question | Done when | Status |
| --- | --- | --- | --- | --- |
| v1.0.0 | Redis read cache | How much does it help? | Report compares cache and MySQL | Measured |
| v1.1.0 | Metrics, timeouts, load shedding | Why did it collapse, and can it fail safely? | Cause shown with evidence | Planned |
| v1.2.0 | Invalidation, stampede protection | How stale can data be? | Failure tests pass | Planned |
| v2.0.0 | Safe ordering | Can it ever oversell? | 10,000 attempts on 100 tickets sell exactly 100 | Planned |
| v3.0.0 | Several instances, Redis failover | What breaks when a node dies? | Kill tests recorded | Planned |
| v4.0.0 | Queue, outbox, reservation expiry | What if a message arrives twice or never? | No lost or duplicate orders | Planned |
| v5.0.0 | Read replicas, then sharding | What consistency do we give up? | Trade-off written in an ADR | Planned |
