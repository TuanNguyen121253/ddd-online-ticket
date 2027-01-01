# Load Generator Bottleneck & Live Plotting Guide (Vegeta + Kitty + `jplot`)

**Environment:** Ubuntu (24.04 / 26.04) — Single-Host Local Benchmarking  
**Affected Pipeline:** `vegeta encode | jq | jaggr | jplot` (`LIVE=1` in Kitty Terminal)  
**Purpose:** Explain why high-RPS tests (`5,000 – 10,000+ RPS`) with live terminal plotting spike System Load (`300%+`) and crash Kitty while the Spring Boot application stays healthy, and how to run clean high-throughput benchmarks.

---

## 1. Incident Observation & Root Cause

During a **10,000 RPS** load test with `LIVE=1` enabled in `claude-vegeta-load-test.sh`:
* **Symptom:** Ubuntu `Sys Load` spiked to **300%+**, the **Kitty terminal crashed**, while the **`ddd-online-ticket` Spring Boot JVM remained alive and healthy**.
* **Root Cause (Client-Side Observer Effect):** On a single machine, running live terminal visualization forces your CPU to execute four heavy pipelines simultaneously:
  1. **`vegeta attack`:** Generating 10,000 HTTP requests/sec and managing TCP sockets.
  2. **`vegeta encode | jq`:** Serializing and parsing **10,000 JSON objects per second** in user space.
  3. **`jaggr`:** Aggregating real-time histograms and percentiles every second.
  4. **`jplot` + Kitty Terminal:** Rendering high-frequency terminal graphics frames via the Kitty graphics protocol, exhausting terminal memory/GPU buffers.

> **Key SRE Takeaway:** When benchmarking on the same machine as the target server, heavy real-time client rendering steals CPU cores from the JVM and distorts latency measurements—or crashes the load generator before you ever find your Java app's true limit.

---

## 2. When to Use `LIVE=1` vs. `LIVE=0`

| Target Load | Recommended Mode | Visualization Tool | Why |
| :--- | :--- | :--- | :--- |
| **`100 – 2,000 RPS`** | **`LIVE=1`** | Kitty `jplot` + Grafana | Safe for visual demos; `jq` + `jaggr` + `jplot` CPU overhead stays low. |
| **`5,000 – 10,000+ RPS`** | **`LIVE=0`** | **Grafana (`http://localhost:3000`)** + post-test `vegeta report` | Writes raw binary `.bin` directly to disk with minimal CPU overhead, letting Spring Boot use full CPU capacity. |

---

## 3. Ubuntu Kernel Tuning for High-RPS Tests (`5,000 – 10,000+ RPS`)

At high request rates, Ubuntu's default TCP settings run out of local client ports (`bind: address already in use`) due to sockets lingering in `TIME_WAIT` for 60 seconds. Apply these temporary kernel settings (reset automatically on reboot) before high-RPS runs:

```bash
# 1. Raise open file descriptor limit for the current terminal session
ulimit -n 65535

# 2. Allow Linux kernel to reuse TIME_WAIT sockets for new outgoing Vegeta connections
sudo sysctl -w net.ipv4.tcp_tw_reuse=1

# 3. Expand ephemeral local port range from ~28k to ~64k ports
sudo sysctl -w net.ipv4.ip_local_port_range="1024 65535"
```

---

## 4. How to Run Clean 10k RPS Benchmarks

1. **Wait 60 seconds** after any previous heavy test so leftover `TIME_WAIT` sockets clear.
2. **Run with `LIVE=0`** to bypass `jq`, `jaggr`, and `jplot`:
   ```bash
   LIVE=0 bash performance-tests/vegeta/claude-vegeta-load-test.sh
   ```
3. **Monitor live in Grafana (`http://localhost:3000`, refresh `5s`)** without terminal rendering overhead.
4. **Generate the terminal report and static HTML chart after the test finishes:**
   ```bash
   run_dir=performance-tests/vegeta/reports/20261231-120000
   vegeta report "$run_dir/rps1000-run1.bin"
   vegeta plot "$run_dir/rps1000-run1.bin" > "$run_dir/rps1000-run1.html"
   ```
