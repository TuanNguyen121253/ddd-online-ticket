# Grafana & Node Exporter Observability Setup Guide

**Purpose:** Step-by-step guide to running Grafana and Node Exporter via Docker, connecting Prometheus as a data source, and importing pre-built dashboards for host metrics and Spring Boot 3 JVM telemetry.

---

## 1. Architecture Overview

```text
[Ubuntu Host Metrics] ──► Node Exporter (:9100)         ──┐
                                                          ├──► Prometheus (:9090) ──► Grafana UI (:3000)
[Spring Boot App]     ──► /actuator/prometheus (:1122) ───┘
```

* **Node Exporter (`pre-event-node-exporter`):** Exposes host hardware and OS metrics (CPU, RAM, disk I/O, network) on port `9100`.
* **Prometheus (`pre-event-prometheus`):** Scrapes metrics from both `banvetau-node-exporter` and `banvetau-springboot` every 5 seconds.
* **Grafana (`pre-event-grafana`):** Queries Prometheus over the internal Docker network (`pre-event-network`) to render real-time dashboards on `http://localhost:3000`.

---
## 2. Required Configuration Files

```ASCII
                    ┌──────────────────────────────────────────┐
                    │   environment/docker-compose-dev.yml     │
                    │  (Defines containers, ports & network)   │
                    └──────┬─────────────────────┬─────────────┘
                           │ mounts              │ joins 'pre-event-network'
                           ▼                     ▼
┌────────────────────────────────────┐   ┌───────────────────────────────┐
│ environment/prometheus/            │   │       Grafana Container       │
│          prometheus.yml            │   │     (pre-event-grafana)       │
│  (Defines scrape jobs & targets)   │   │  URL: http://localhost:3000   │
└──────┬──────────────────────┬──────┘   └───────────────┬───────────────┘
       │ scrapes              │ scrapes                  │ queries data source
       │ (:9100)              │ (:1122)                  │ (http://pre-event-prometheus:9090)
       ▼                      ▼                          ▼
┌──────────────┐   ┌─────────────────────────────────────────────────────┐
│Node Exporter │   │    ddd-start/src/main/resources/application.yml     │
│  Container   │   │  - server.port: 1122                                │
│(port: 9100)  │   │  - management.endpoints: /actuator/prometheus       │
└──────────────┘   │  - management.metrics.tags.application:             │
                   │        "ddd-online-ticket" ──► populates Grafana UI │
                   └─────────────────────────────────────────────────────┘
                                         │
                   ┌─────────────────────┴─────────────────────┐
                   │ connects via host ports                   │
                   ▼                                           ▼
        ┌─────────────────────┐                     ┌─────────────────────┐
        │   MySQL Container   │                     │   Redis Container   │
        │  (host port: 3306)  │                     │  (host port: 6319)  │
        └──────────┬──────────┘                     └─────────────────────┘
                   │ mounts on first init
                   ▼
        ┌─────────────────────┐
        │ environment/mysql/  │
        │ init/               │
        │  database_init.sql  │
        └─────────────────────┘

```

```mermaid
flowchart TD
    DC["<b>environment/docker-compose-dev.yml</b><br/>(Containers, Ports & pre-event-network)"]
    PROM_YML["<b>environment/prometheus/prometheus.yml</b><br/>(Scrape Jobs & Targets)"]
    GRAFANA["<b>Grafana Container</b><br/>(pre-event-grafana :3000)"]
    NODE["<b>Node Exporter Container</b><br/>(pre-event-node-exporter :9100)"]
    APP_YML["<b>ddd-start/.../application.yml</b><br/>(port: 1122 | /actuator/prometheus<br/>tag: application=ddd-online-ticket)"]
    MYSQL["<b>MySQL Container</b><br/>(host port: 3306)"]
    REDIS["<b>Redis Container</b><br/>(host port: 6319)"]
    SQL["<b>environment/mysql/init/database_init.sql</b><br/>(Initial DB Schema)"]

    DC -- "mounts config" --> PROM_YML
    DC -- "joins network" --> GRAFANA
    PROM_YML -- "scrapes (:9100)" --> NODE
    PROM_YML -- "scrapes (:1122)" --> APP_YML
    GRAFANA -- "queries (http://pre-event-prometheus:9090)" --> PROM_YML
    APP_YML -- "connects (:3306)" --> MYSQL
    APP_YML -- "connects (:6319)" --> REDIS
    MYSQL -- "mounts on first init" --> SQL
```

Ensure the following configurations are present across your Docker, Prometheus, and Spring Boot files before starting the stack.

### 2.1 `../../environment/docker-compose-dev.yml`
Configure `prometheus` with `host.docker.internal` (so it can reach Spring Boot running on your Ubuntu host) and attach `node-exporter` and `grafana` to `pre-event-network`:

```yaml
services:
  prometheus:
    image: prom/prometheus:latest
    container_name: pre-event-prometheus
    restart: unless-stopped
    user: "1000:1000"
    extra_hosts:
      # Allows Prometheus inside Docker to reach Spring Boot on the Ubuntu host (port 1122)
      - "host.docker.internal:host-gateway"
    ports:
      - "9090:9090"
    volumes:
      - ./prometheus/prometheus.yml:/etc/prometheus/prometheus.yml
      - ./data/prometheus_data:/prometheus
    networks:
      - pre-event-network

  node-exporter:
    image: prom/node-exporter:latest
    container_name: pre-event-node-exporter
    restart: unless-stopped
    ports:
      - "9100:9100"
    networks:
      - pre-event-network

  grafana:
    image: grafana/grafana
    container_name: pre-event-grafana
    restart: unless-stopped
    environment:
      - GF_SECURITY_ADMIN_PASSWORD=admin
      - GF_USERS_ALLOW_SIGN_UP=false
      - GF_SERVER_DOMAIN=localhost
      - GF_LOG_MODE=console file
      - GF_LOG_FILTERS=alerting.notifier.slack:debug alertmanager:debug ngalert:debug
    ports:
      - "3000:3000"
    networks:
      - pre-event-network
    volumes:
      - grafana_storage:/var/lib/grafana

volumes:
  grafana_storage:
```

---

### 2.2 `../../environment/prometheus/prometheus.yml`
Define scrape jobs for both `node-exporter` (inside Docker) and your Spring Boot application (on the Ubuntu host):

```yaml
scrape_configs:
  - job_name: "banvetau-prometheus"
    static_configs:
      - targets: ["localhost:9090"]

  - job_name: "banvetau-node-exporter"
    scrape_interval: 5s
    static_configs:
      - targets: ["pre-event-node-exporter:9100"]

  - job_name: "banvetau-springboot"
    scrape_interval: 5s
    metrics_path: "/actuator/prometheus"
    static_configs:
      - targets: ["host.docker.internal:1122"]
```

---

### 2.3 `../../ddd-start/src/main/resources/application.yml`
Expose Actuator endpoints and attach the `application` metric tag required by Grafana's Spring Boot dashboards:

```yaml
management:
  health:
    circuitbreakers:
      enabled: true
  endpoints:
    web:
      exposure:
        include:
          - "*"
  metrics:
    tags:
      # Required for Grafana Spring Boot Dashboards (ID 19004 / 12900) to populate the "Application" dropdown
      application: ${spring.application.name:ddd-online-ticket}
  endpoint:
    health:
      show-details: always
    prometheus:
      enabled: true
```
---

## . Start the Monitoring Containers

Start Grafana and Node Exporter alongside your existing services using `../../environment/docker-compose-dev.yml`:

```bash
docker compose -f environment/docker-compose-dev.yml up -d
```

Verify in Prometheus (`http://localhost:9090/targets`) that both **`banvetau-node-exporter`** and **`banvetau-springboot`** show **State: `UP`**.

---

## . Connect Prometheus Data Source in Grafana

1. Open Grafana in your browser: **`http://localhost:3000`**
   * **Username:** `admin`
   * **Password:** `admin` (configured via `GF_SECURITY_ADMIN_PASSWORD` in `docker-compose-dev.yml`)
2. Navigate to **Connections** ➔ **Data sources** ➔ **Add data source** ➔ **Prometheus**.
   ![Prometheus Data Source](images/grafana-prometheus-data-source-1.png)

3. Set **Prometheus server URL** to the Docker container address (do **not** use `localhost`, as Grafana runs inside its own container):
   ```text
   http://pre-event-prometheus:9090
   ```
   ![Prometheus Server Url](images/grafana-prometheus-server-url-2.png)

4. Click **Save & test** and confirm the green message: *"Successfully queried the Prometheus API"*.

---

## 4. Import Pre-Built Dashboards

### Dashboard A: Host System Metrics (Node Exporter)
1. In Grafana, click **`+` (Create)** in the top-right menu ➔ **Import dashboard**.
2. Enter Dashboard ID **`1860`** (*Node Exporter Full*) and click **Load**.
   ![Node Exporter Import Id](images/grafana-node-exporter-import-id-1.png)
3. Select your **Prometheus** data source from the dropdown and click **Import**.
4. Set the time range (top-right) to **`Last 5 minutes`** and refresh rate to **`5s`** to view live CPU, memory, and disk usage.

> **Verification Screenshot (Node Exporter):**  
> ![Node Exporter Dashboard](images/grafana-node-exporter-dashboard-2.png)

---

### Dashboard B: Spring Boot 3.x & JVM Metrics
1. Click **`+` (Create)** ➔ **Import dashboard**.
2. Enter Dashboard ID **`19004`** (*Spring Boot 3.x Statistics*) and click **Load**.
   *(Note: Use `19004` rather than legacy `4701`, which has compatibility issues with modern Grafana and Spring Boot 3.)*
3. Select your **Prometheus** data source and click **Import**.
4. Confirm the top-left **Application** dropdown auto-selects **`ddd-online-ticket`** (populated via `management.metrics.tags.application` in `application.yml`).

> **Verification Screenshot (Spring Boot JVM & HTTP Metrics):**
> ![Spring Boot 3 Dashboard](images/grafana-spring-boot-3-dashboard.png)

### Note on Legacy JVM Dashboards (`4701` vs. `19004`):
Avoid importing the older **JVM (Micrometer) Dashboard (`ID: 4701`)**. It relies on deprecated Grafana legacy graph panels, outdated data source UID variables (`${DS_PROMETHEUS}`), and Spring Boot 2 metric conventions—which causes panels to display **`N/A`** even when Prometheus is actively scraping your application.

**Recommended Alternative:** Always use **`ID: 19004`** (*Spring Boot 3.x Statistics*) or **`ID: 12900`** (*SpringBoot APM Dashboard*), which are maintained for modern Grafana versions and Spring Boot 3 / Micrometer metrics.
