# Performance & Load Testing Guide (`performance-tests/`)

**Target Application:** `ddd-online-ticket` (`http://localhost:1122`)  
**Tools:** **Vegeta** (fixed-rate CLI load testing) & **Grafana k6** (scripted auto-ramping load testing)

---

## 1. Directory Structure

```text
performance-tests/
├── README.md                       <-- This quick-reference guide
├── claude-vegeta-load-test.txt     <-- Target HTTP endpoints for Vegeta
├── gemini-k6-ticket-ramp-vus.js    <-- k6 script: auto-ramps concurrent Virtual Users (50 -> 1,000 VUs)
├── gemini-k6-ticket-ramp-rps.js    <-- k6 script: auto-ramps exact Request Rate (200 -> 2,500 RPS)
└── reports/                        <-- Git-ignored output directory for .bin and .html latency reports
```

---

## 2. Pre-Flight Checklist (Before Running Any Script)

1. **Start Docker Infrastructure (MySQL, Redis, Prometheus, Grafana, Exporters):**
   ```bash
   docker compose -f environment/docker-compose-dev.yml up -d
   ```
2. **Start Spring Boot Application (`ddd-start`):** Ensure it is running on port **`1122`**.
3. **Open Grafana Live Monitoring (`http://localhost:3000`):**
   * Login: `admin` / `admin`
   * Set top-right time range to **`Last 5 minutes`** and auto-refresh to **`5s`**.
   * Open **Spring Boot 3.x (`ID: 19004`)**, **MySQL Overview (`ID: 7362`)**, and **Node Exporter (`ID: 1860`)**.

---

## 3. How to Run Vegeta Scripts (Fixed-Rate Attacks)

Vegeta hammers an endpoint at a **constant request rate (RPS)** to find the exact breaking point. The bash wrapper automatically applies `ulimit -n 65535` and saves an interactive HTML chart into `performance-tests/reports/`.

### First-Time Permission Setup (Run Once)
```bash
chmod +x performance-tests/claude-vegeta-load-test.sh
```

### Run Attacks
```bash
# High-Load Attack 10,000 requests/sec and 12,000 requests/sec for 120 seconds, repeat run 3 times, LIVE_PLOT=1 open kitty terminal to plot live latency chart
RATES="10000 120000" LIVE_PLOT=1 RUNS=3 DURATION=120s URL=http://localhost:1122/ticket/l2-cache/1/detail/1 ./performance-tests/claude-vegeta-load-test.sh

# Read `claude-vegeta-load-test.s` for more details.
```

### View Vegeta Visual Latency Chart
Open the generated HTML report in your browser:
```bash
xdg-open performance-tests/reports/vegeta-1000rps.html
```

---

## 4. How to Run Grafana k6 Scripts (Auto-Scaling Ramp Attacks)

k6 automatically scales load up and down in stages during a single test run and checks pass/fail SLA thresholds (`p95 latency` and `error rate < 1%`).

```bash
# Always raise open socket limit in your terminal before running k6
ulimit -n 65535

# Option A: Auto-ramp concurrent Virtual Users (50 -> 200 -> 500 -> 1,000 VUs)
k6 run performance-tests/gemini-k6-ticket-ramp-vus.js

# Option B: Auto-ramp exact Requests Per Second (200 -> 1,000 -> 2,500 RPS)
k6 run performance-tests/gemini-k6-ticket-ramp-rps.js
```

---

## 5. How to Read Results & Prove Cache Efficiency

### Terminal Report Checklist (Vegeta & k6)
* **Throughput (`Requests throughput` / `http_reqs`):** The actual Requests Per Second (RPS) your Java server sustained. If `throughput` drops below the target `rate`, your server has reached saturation.
* **Tail Latency (`p95` / `p99`):**
  * **With Redis L2 Cache Hit:** Expect `p95` around **2ms – 15ms**.
  * **Without Cache (Direct MySQL):** Expect `p95` to climb to **50ms – 300ms+** under heavy load.
* **Success Rate (`Success ratio` / `http_req_failed`):** Must remain **`100.00%`** (`0.00%` failed).

### Grafana Dashboard Verification
| Dashboard | Metric to Watch | Healthy Cached Behavior |
| :--- | :--- | :--- |
| **Spring Boot 3.x (`19004`)** | **HikariCP Active Connections** | Stays at **`0`** during 1,000+ RPS (proves Redis is serving all reads). |
| **Spring Boot 3.x (`19004`)** | **Tomcat Busy Threads** | Stays well below max (`200`). If pinned at `200`, requests are queuing. |
| **MySQL Overview (`7362`)** | **Queries Per Second (QPS)** | Stays flat near **`0–2 QPS`** despite 1,000+ HTTP RPS hitting Spring Boot. |
| **Node Exporter (`1860`)** | **CPU Busy % & TCP `TIME_WAIT`** | Shows whether host CPU or ephemeral TCP ports are the bottleneck. |

---

## 6. Simulating a Cache Miss / Cache Stampede Test

To observe the difference between cached and uncached performance in Grafana:
1. Flush Redis keys before starting an attack:
   ```bash
   docker exec -it pre-event-redis redis-cli FLUSHDB
   ```
2. Immediately launch `./performance-tests/vegeta-ticket-attack.sh 1000 20s` and watch **MySQL QPS** spike on the first second before Redis caches the response.
