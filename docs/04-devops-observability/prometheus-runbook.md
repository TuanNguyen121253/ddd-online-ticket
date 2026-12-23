# Local Environment & Prometheus Observability Runbook

**Purpose:** Step-by-step guide to starting the local Docker infrastructure stack (`docker-compose-dev.yml`), launching the `ddd-online-ticket` Spring Boot application, and verifying Actuator and Prometheus metrics scraping.

---

## 1. Prerequisites & Folder Permissions (Ubuntu)

Before starting Docker for the first time, ensure local volume directories exist and are owned by your current Ubuntu user (`1000:1000`) to avoid `Permission denied` errors:

```bash
mkdir -p environment/data/{db_data,redis_data,prometheus_data}
sudo chown -R USER:USER environment/data
```

---

## 2. Start Docker Infrastructure Stack

Start MySQL, Redis, and Prometheus in detached mode using `../../environment/docker-compose-dev.yml`:

```bash
docker compose -f environment/docker-compose-dev.yml up -d
```

### Verify Containers Are Running
```bash
docker compose -f environment/docker-compose-dev.yml ps
```
Confirm all services (`MySQL`, `Redis`, `pre-event-prometheus`) show status **`Up`**.

---

## 3. Start the Spring Boot Application (`ddd-start`)

Run the application from your IDE (`StartApplication.java`) or via Maven from the project root:

```bash
mvn spring-boot:run -pl ddd-start
```
Once started, the application listens on port **`1122`**.

---

## 4. Verify Actuator & Prometheus Metrics

### Step 1: Verify Spring Boot Actuator Endpoints
Open your browser or run `curl` to verify Actuator and the Prometheus scrape endpoint are exposed:

* **URL:** `http://localhost:1122/actuator`
* **Prometheus Raw Metrics URL:** `http://localhost:1122/actuator/prometheus`

> **Expected Result (Screenshot 1):**  
> Navigating to `http://localhost:1122/actuator` displays the JSON `_links` index containing `"self"`, `"health"`, and `"prometheus"`.  
> ![Prometheus Actuator Endpoints](images/prometheus-actuator-endpoints.png)`)

---

### Step 2: Verify Prometheus Target Scraping
Open the Prometheus web UI to confirm Prometheus is actively scraping your Spring Boot application as configured in `../../environment/prometheus/prometheus.yml`:

* **URL:** `http://localhost:9090/targets`

> **Expected Result (Screenshot 2):**  
> Under the job name defined in `prometheus.yml`, the target endpoint (`host.docker.internal:1122/actuator/prometheus` or `<host-ip>:1122/actuator/prometheus`) displays **State: `UP`** (in green) with a recent `Last Scrape` timestamp and zero errors.  
> ![Prometheus Targets](images/prometheus-targets.png)`)*

---

## 5. Quick Troubleshooting

| Issue | Possible Cause | Fix |
| :--- | :--- | :--- |
| **`http://localhost:1122/actuator/prometheus` returns `404`** | Missing `micrometer-registry-prometheus` dependency or endpoint not exposed in `application.yml`. | Verify `management.endpoints.web.exposure.include: health,info,prometheus` in `../../ddd-start/src/main/resources/application.yml`. |
| **Prometheus Target shows `DOWN` (`Connection refused`)** | Prometheus inside Docker cannot reach `localhost:1122` on your Ubuntu host. | Ensure `extra_hosts: ["host.docker.internal:host-gateway"]` is set in `docker-compose-dev.yml` and `targets: ['host.docker.internal:1122']` is set in `prometheus.yml`. |
| **Prometheus container exits on startup (`permission denied`)** | `../../environment/data/prometheus_data` is owned by `root`. | Run `sudo chown -R 1000:1000 environment/data/prometheus_data` and restart the container. |
