# Load Testing Tools Installation & Setup Guide (Vegeta & Grafana k6)

**Environment:** Ubuntu (24.04 / 26.04)  
**Target Service:** `ddd-online-ticket` (`http://localhost:1122`)  
**Purpose:** Install and verify **Vegeta** (for constant-rate CLI stress testing) and **Grafana k6** (for scripted, auto-ramping performance testing) to benchmark throughput (RPS), latency percentiles, and cache efficiency.

---

## 1. Tool Roles in This Project

| Tool | Type | Primary Use Case |
| :--- | :--- | :--- |
| **Vegeta** | CLI Constant-Rate Load Tester | Quick terminal attacks at a fixed request rate (`-rate=1000`) to find immediate breaking points and verify L1/L2 cache hits. |
| **Grafana k6** | Scripted Performance Testing Engine | JavaScript-based load tests with automatic traffic ramping (`stages`), SLA pass/fail thresholds, and multi-step user flows. |

---

## 2. Install Vegeta on Ubuntu

### Install Latest Binary Release `v12.13.0`
https://github.com/tsenart/vegeta/releases/download/v12.13.0/vegeta_12.13.0_linux_amd64.tar.gz

```bash
VEGETA_VERSION="12.13.0"
ARCH="amd64" # Use arm64 for ARM machines
ARCHIVE_DIR="$HOME/Downloads/local-engineering-workstation/archives/performance-testing"
ARCHIVE_FILE="${ARCHIVE_DIR}/vegeta_${VEGETA_VERSION}_linux_${ARCH}.tar.gz"

mkdir -p "${ARCHIVE_DIR}"
curl -fL "https://github.com/tsenart/vegeta/releases/download/v${VEGETA_VERSION}/vegeta_${VEGETA_VERSION}_linux_amd64.tar.gz" -o "${ARCHIVE_FILE}"

# Extract directly to /usr/local/bin without removing the archive
sudo tar -xzf "${ARCHIVE_FILE}" -C /usr/local/bin vegeta
# chmod 0755 Make the binary executable by everyone (rwxr-xr-x), writable only by root
sudo chmod 0755 /usr/local/bin/vegeta

# Verify installation
vegeta -version
```

---

## 3. Install Grafana k6 on Ubuntu

Add the official Grafana k6 APT repository and install `k6`:

```bash
# 1. Remove the broken keyring file
sudo rm -f /usr/share/keyrings/k6-archive-keyring.gpg
# 2. Download the official k6 public key directly from dl.k6.io and dearmor it
curl -fsSL https://dl.k6.io/key.gpg | sudo gpg --dearmor -o /usr/share/keyrings/k6-archive-keyring.gpg
# 3. Allow APT's _apt user to read the keyring
sudo chmod 0644 /usr/share/keyrings/k6-archive-keyring.gpg
# 4. Update package lists and install k6
sudo apt-get update && sudo apt-get install -y k6

# Verify installation
k6 version
`k6 v2.4.0 (commit/dd9395906d, go1.26.11, linux/amd64)`
```

---

## 4. Prepare Test Directory & Git Ignore Rules

Create a dedicated directory in the project root to store future k6 scripts, Vegeta target lists, and ignore raw binary/HTML test reports:

```bash
mkdir -p performance-tests/reports
```

Add the following line to your root `../../.gitignore` so large benchmark output files (`*.bin`, `*.html`, `*.json`) are not tracked by Git:
```text
performance-tests/reports/
```

---

## 5. Prerequisites Before Running Any Load Test

1. **Raise Ubuntu Open File Limits (`ulimit`):** High-concurrency attacks (500+ RPS) open hundreds of concurrent TCP sockets. Ensure your terminal session allows enough open file descriptors:
   ```bash
   # ulimit (User Limit) -n controls the max open file descriptors (in Linux, every network socket is a file).
   # Ubuntu defaults to 1024, which causes Vegeta/k6 to crash with "socket: too many open files" under heavy load.
   
   # 1. Check current limit (usually 1024)
   ulimit -n
   # 2. Raise limit to 65535 (max TCP port range) for the current terminal session only
   ulimit -n 65535
   # 3. Reset back to Ubuntu default manually after testing (or simply close the terminal tab)
   ulimit -n 1024
   ```
2. **Start Docker & Spring Boot:** Ensure MySQL, Redis, Prometheus, Grafana (`../../environment/docker-compose-dev.yml`), and `ddd-start` (`port 1122`) are all running.
3. **Open Grafana Dashboards (`http://localhost:3000`):** Set auto-refresh to **`5s`** on **Spring Boot 3.x (`ID: 19004`)**, **Node Exporter (`ID: 1860`)**, and **MySQL Overview (`ID: 7362`)** to observe live system behavior during tests.
