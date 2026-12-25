# Local Observability & Runtime Telemetry Runbook (`ddd-online-ticket`)

**Audience:** Developers, SREs & AI Coding Agents  
**Scope:** Local Docker Compose observability stack (`environment/docker-compose-dev.yml`), Spring Boot Actuator/Prometheus endpoints, and application-level load-test telemetry (`app.log` via `RuntimePoolMonitor`).  
**Goal:** Start the local infrastructure and Spring Boot application, verify all scrape targets and thread/connection pools, and diagnose high-RPS bottlenecks during Vegeta load tests.

---

## 1. Prerequisites & Service Ports

Before starting the stack, ensure Docker Engine, OpenJDK 21, and IntelliJ IDEA are installed.

| Component | Container / Process | Host Port | Purpose |
| :--- | :--- | :--- | :--- |
| **Spring Boot App** | `com.ddd.StartApplication` (IntelliJ) | `1122` | REST API (`ddd-controller`) & `/actuator/*` metrics |
| **MySQL 8.0** | `pre-event-mysql` | `3316` | Primary relational database (`vetautet`) |
| **Redis 8.12.1** | `pre-event-redis` | `6319` | L2 distributed cache & Redisson distributed locks |
| **Prometheus** | `pre-event-prometheus` (`v3.16.0`) | `9090` | Scrapes Spring Boot & infrastructure exporters |
| **Grafana** | `pre-event-grafana` (`13.3.2`) | `3000` | Visualization dashboards (`19004`, `1860`, `7362`) |
| **Node Exporter** | `pre-event-node-exporter` (`v1.13.1`) | `9100` | Ubuntu host CPU, memory, disk, and load metrics |
| **MySQL Exporter** | `pre-event-mysqld-exporter` (`v0.21.0`) | `9104` | InnoDB, processlist, and query response metrics |
| **Redis Exporter** | `pre-event-redis-exporter` (`v1.100.0`) | `9121` | Redis memory, connected clients, and ops/sec |

---

## 2. Step-by-Step Startup & Verification

### Step 1: Start Backing Services & Monitoring Stack
From the repository root (`ddd-online-ticket/`):

```bash
docker compose -f environment/docker-compose-dev.yml up -d
docker compose -f environment/docker-compose-dev.yml ps
```

* **If Prometheus exits with permission denied (`open /prometheus/queries.active: permission denied`):**
  See `docs/04-devops-observability/docker-ubuntu-permissions.md` or run:
  ```bash
  sudo chown -R 1000:1000 ./environment/data/prometheus_data
  docker compose -f environment/docker-compose-dev.yml restart prometheus
  ```

### Step 2: Start Spring Boot in IntelliJ IDEA
1. Open the **`Java DDD Online Ticket`** Application Run/Debug Configuration:
   * **Module / Classpath:** `-cp ddd-start` (Java 21 SDK)
   * **Main Class:** `com.ddd.StartApplication`
   * **Working Directory:** Repository root (`.../ddd-online-ticket`)
2. Click **Run** (or **Debug**).
3. Verify `app.log` is created in the repository root and check the startup configuration lines emitted by `RuntimePoolMonitor`:

```bash
grep "\[Config-" app.log
```

**Expected `[Config-*]` Startup Output:**
* `[Config-Tomcat] port=1122, minThreads=10, maxThreads=200, maxConnections=8192, acceptCount=100`
* `[Config-Jackson] indentOutput=...` *(Note: set `spring.jackson.serialization.indent-output: false` before 20k+ RPS benchmarks)*
* `[Config-Hikari] maxPoolSize=100, minIdle=20, connectionTimeoutMs=3000, leakDetectionMs=5000`
* `[Config-JPA] showSql=...` *(Note: set `spring.jpa.show-sql: false` before high-RPS load tests to avoid log I/O bottlenecks)*
* `[Config-Redis] 127.0.0.1:6319, factory=LettuceConnectionFactory, lettucePool(maxActive=10, maxIdle=5, minIdle=5), ...`
* `[Config-Redisson] connectionPool=64, minIdle=24, subscriptionPool=50, nettyThreads=...`
* `[Config-JVM] java=21..., cpus=..., maxHeapMb=..., maxOpenFiles=...` *(Verify `maxOpenFiles` is `65535` or higher for high-RPS tests)*

### Step 3: Verify Actuator & Prometheus Scrape Endpoints

```bash
# 1. Application health (includes database, Redis, and Resilience4j indicators)
curl -s http://localhost:1122/actuator/health | jq

# 2. Verify Tomcat MBean thread metrics are exposed (requires server.tomcat.mbeanregistry.enabled: true)
curl -s http://localhost:1122/actuator/metrics/tomcat.threads.busy | jq
curl -s http://localhost:1122/actuator/metrics/tomcat.threads.config.max | jq

# 3. Verify Prometheus scrape endpoint
curl -s http://localhost:1122/actuator/prometheus | grep tomcat_threads

# 4. Verify Resilience4j CircuitBreaker and RateLimiter states
curl -s http://localhost:1122/actuator/circuitbreakers | jq
```

* Open **Prometheus Targets** at `http://localhost:9090/targets` and confirm `spring-boot`, `node-exporter`, `mysqld-exporter`, and `redis-exporter` all show **`UP`**.
* Open **Grafana** at `http://localhost:3000` (`admin` / `admin`) and open **Spring Boot 3 Dashboard (`19004`)** to view live Tomcat threads, HikariCP connections, and JVM heap.

---

## 3. Monitoring Live Load Tests (`app.log` Telemetry)

During Vegeta runs (`./performance-tests/claude-vegeta-load-test.sh`), `RuntimePoolMonitor` samples peak thread/connection usage every **100ms** and writes a **`[Live]`** summary line every **1 second** while traffic is active:

```bash
tail -f app.log | grep -E "\[(Live|Alert)\]"
```

### How to Diagnose `[Live]` & `[Alert]` Output

| Symptom in `app.log` | What It Means (Root Cause) | Remediation |
| :--- | :--- | :--- |
| `tomcat(peakBusy=200/200 peakQueue>0)` + `[Alert] Tomcat queue reached ...` + client `Broken pipe` | **Tomcat worker thread starvation.** All 200 platform threads are blocked waiting on downstream I/O or locks. | Check `lock(avgWaitMs)` and `hikari(peakWaiting)`. If threads are blocked on network I/O at >25k RPS, test Java 21 Virtual Threads (`spring.threads.virtual.enabled: true`). |
| `cache(hit=... miss=...)` with high `lock(waits=... avgWaitMs=...)` or `lockTimeouts > 0` | **Redisson distributed lock contention.** Threads are serializing on `RLock` or `RLock` is being acquired on cache hits. | Ensure double-checked locking only acquires `RLock` on L2 cache misses, not on cache hits. |
| `hikari(peakActive=100 peakWaiting>0 timeouts>0)` + `[Alert] ... waited for a MySQL connection` | **MySQL / HikariCP exhaustion.** Cache misses or penetration are overwhelming MySQL. | Verify Redis L2 hit rate, add short-TTL null markers for missing IDs, or inspect slow SQL queries. |
| `jvm(systemCpu=~100%)` while `jvm(cpu)` is lower | **Single-host load generator saturation.** Vegeta + Docker + JVM are competing for CPU on the same machine. | Ensure `LIVE=0` is set in `claude-vegeta-load-test.sh` for `RATES >= 9000` (`LIVE=1` with `jplot` spikes CPU > 200%). |
| `jvm(gc>0 gcMs>50)` | **Stop-the-world Garbage Collection pauses** stalling incoming requests during high allocation bursts. | Set `spring.jackson.serialization.indent-output: false` and `spring.jpa.show-sql: false`, or tune JVM GC flags. |
| `r4j(rateRejected>0)` or `breakerRejected>0` | **Intentional Resilience4j shedding** (`429 Too Many Requests` or `OPEN` circuit breaker). | Expected on throttled endpoints (`WelcomeController`); verify `TicketDetailController` is not using low-limit test configs (`backendA`/`backendB`) during capacity tests. |

---

## 4. Quick Troubleshooting Checklist

1. **`app.log` is missing after starting the app:**
   * Check **Working directory** in IntelliJ Run Configuration (`Java DDD Online Ticket`). It must point to the repository root (`.../ddd-online-ticket`), and `logging.file.name: app.log` must exist in `ddd-start/src/main/resources/application.yml`.
2. **`/actuator/metrics/tomcat.threads.busy` returns `404 Not Found`:**
   * Verify `server.tomcat.mbeanregistry.enabled: true` is set in `ddd-start/src/main/resources/application.yml` and restart the application.
3. **`AsyncRequestNotUsableException: Broken pipe` in `app.log` during Vegeta runs:**
   * **What the client sees:** Vegeta records `context deadline exceeded` (client timeout) and closes the TCP socket before Spring Boot finishes writing the response.
   * **Action:** Check `[Alert] Tomcat queue` in `app.log`—increase `server.tomcat.threads.max` (e.g., `200`), disable `show-sql` / `indent-output`, and check lock wait times.
