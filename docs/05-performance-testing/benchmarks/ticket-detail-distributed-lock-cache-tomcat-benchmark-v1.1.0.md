# Benchmark: Tomcat `threads.max` 10 vs 200

Date: 2026-12-26 · Endpoint: `GET /ticket/distributed-lock-l2-cache/1/detail/1`

Vegeta script
```bash
RATES="10000 12000 15000" RUNS=3 DURATION=120s URL=http://localhost:1122/ticket/distributed-lock-l2-cache/1/detail/1 ./performance-tests/claude-vegeta-load-test.sh
```

## 1. Conclusion

**Choose 200 over 10.**

- At 10,000 RPS, p99 fell from 128 ms to 11 ms.
- At 12,000 RPS, all 3 runs reached 100% success (10 threads: one run collapsed to 79%).
- At 15,000 RPS, both settings fail. 200 threads fails less badly.

200 is Tomcat's default. This test shows it is better than 10, not that it is the best value.

**Treat 12,000 RPS as the current limit** for 200 threads on this laptop, with tail latency up to 367 ms in one run.

## 2. Test conditions

| Item | Both tests |
| --- | --- |
| Day, endpoint, machine | Same |
| App process | Restarted for each setting |
| Load | 10k, 12k, 15k RPS; 3 runs of 120 s; 60 s warm-up at 500 RPS |
| Other settings | max-connections 8,192, accept-count 100, `show-sql` and `indent-output` on |

One difference: the 200-thread test started with an empty cache (section 7). This happened during warm-up.

## 3. Vegeta results

Median of 3 runs. Latency columns are read as p50, p95, p99, max (the CSV header names only three of the four).

| RPS | Threads | Success (range) | Throughput | p50 ms | p95 ms | p99 ms | Max ms |
| ---: | ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 10,000 | 10 | 100% | 10,000 | 0.75 | 20 | 128 | 300 |
| 10,000 | 200 | 100% | 10,000 | 0.77 | 2.2 | 11 | 88 |
| 12,000 | 10 | 79–100% | 11,992 | 18 | 185 | 374 | 599 |
| 12,000 | 200 | 100% | 12,000 | 1.3 | 56 | 136 | 427 |
| 15,000 | 10 | 67–83% | 1,993 | 7,351 | 34,022 | 42,951 | 80,946 |
| 15,000 | 200 | 99.9–99.95% | 5,357 | 1,763 | 3,013 | 3,854 | 31,002 |

At 15,000 RPS, a success rate near 100% with 200 threads does **not** mean it passed: it delivered about a third of the target, with latency in seconds. Its third run was better (8,425 RPS, p50 25 ms) but still failed.

## 4. How Tomcat handles a request

```
 Vegeta
   |  TCP connect
   v
 [ OS accept queue ]        accept-count = 100 (used when connections are full)
   |  Acceptor thread
   v
 [ Open connections ]       max-connections = 8,192
   |  Poller thread: which connection has a request ready?
   v
 [ Task queue ]             requests waiting for a worker
   |
   v
 [ Worker threads ]         threads.max = 10 or 200
   |  controller -> service -> Redis GET -> JSON
   v
 Response. The thread then takes the next request.
```

An idle connection does not use a worker thread. A request being processed does, **including the time it waits for Redis**.

```
 one worker thread, one request
 |--CPU--|.......waiting for Redis.......|--CPU: build JSON--|
 ^ thread is taken for this whole period
```

## 5. What 200 changes

```
 threads.max = 10                        threads.max = 200

 burst arrives                           burst arrives
      |                                       |
 [queue ##########]  up to 6,478         [queue #]  up to 440
      |                                       |
 [10 of 10 busy]                         [typically 10-12 busy,
  no spare worker                          up to 143 in a burst]
      |                                       |
 queue drains slowly                     spare workers absorb it
      v                                       v
 p99 = 128 ms                            p99 = 11 ms
                        (both at 10,000 RPS)
```

The average demand is about the same, so p50 barely changes. **The difference is in the bursts.** At 10,000 RPS the 200-thread app typically used 10–12 threads but sometimes needed over 130. With a cap of 10, that excess waits in the queue.

## 6. Evidence from `app.log`

Per-second values, over about 118 s of each run. "Typical" is the median; a range covers the 3 runs.

| RPS | Threads | Busy typical / peak | Queue typical | Queue peak | App ms | Redis ms |
| ---: | ---: | --- | ---: | ---: | --- | --- |
| 10,000 | 10 | 10 / 10 | 58–66 | 6,478 | 0.57 | 0.23 |
| 10,000 | 200 | 10–12 / 143 | 3–4 | 440 | 0.54–0.55 | 0.23 |
| 12,000 | 10 | 10 / 10 | 94–3,766 | 8,182 | 0.65–4.3 | 0.26–0.95 |
| 12,000 | 200 | 21–53 / 200 | 10–55 | 4,548 | 0.78–1.4 | 0.33–0.56 |
| 15,000 | 10 | 10 / 10 | 6,611–7,295 | 8,182 | 4.4–4.6 | 0.94–0.97 |
| 15,000 | 200 | 200 / 200 | 4,263–7,803 | 7,991 | 14–41 | 6–19 |

Requests the app completed in a 15,000 RPS run (target 1.8 million):

| 10 threads | 200 threads |
| --- | --- |
| 245,000–286,000 | 737,000–1,229,000 |

Every response the app recorded was HTTP 200, and no errors were logged. Vegeta's failures happened where the app's metrics do not see them; its status codes and error set are needed to explain them.

### Why 15,000 RPS still fails with 200 threads

- All 200 threads are busy and about 8,000 requests are queued.
- The whole machine is at 98–100% CPU, while the app has only 18–19% in the two worst runs.
- App time per request rises from under 1 ms to 14–41 ms.

More threads cannot add CPU. The likely limit is that the app, Redis, monitoring and Vegeta share one laptop. Which process takes the CPU has not been measured.

The previous day (12-25), 200 threads passed 15,000 RPS in 2 of 3 runs per endpoint. That did not repeat today, so 15,000 RPS is not a dependable result.

## 7. The distributed lock worked

At the start of the 200-thread warm-up the key was not in Redis:

| Measure | Value |
| --- | ---: |
| Requests that missed the cache | 200 |
| Database loads | **1** |
| Found the cache filled after getting the lock | 199 |
| Lock timeouts | 0 |
| Average lock wait | 533 ms |

The lock turned 200 possible database reads into one. It also shows a cost: all 200 worker threads were busy waiting during that moment. The average wait is well over half of the 1 s limit, so a slower database load could cause timeouts.

The 10-thread test had no misses, so the two settings cannot be compared on this.

## 8. Next steps

1. Keep `threads.max: 200`.
2. Turn off `show-sql` and `indent-output`, then repeat 10k, 12k and 15k.
3. Set `spring.jpa.open-in-view: false` (the app warns about it at startup).
4. Record CPU per process (`pidstat -u 5`, `docker stats`), or run Vegeta on another machine.
5. Keep `max-connections` at 8,192.
6. Later, try 100 threads. Peaks of 143 to 200 suggest a smaller cap would queue more, but only a test can tell.
7. Add the local cache, and compare against this result.