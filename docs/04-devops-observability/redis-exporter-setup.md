# Setting Up `oliver006 redis_exporter` v1.100.0

## `docker-compose-dev.yml` and `prometheus.yml` Configuration (v0.21.0)

```yaml
services:
  redis-exporter:
    image: oliver006/redis_exporter:v1.100.0
    container_name: pre-event-redis-exporter
    restart: unless-stopped
    command: --redis.addr=redis:6379
    ports:
      - 9121:9121
    networks:
      - pre-event-network
```

```yaml
scrape_configs:
    # 5. REDIS EXPORTER (CACHE METRICS)
    # source: https://github.com/oliver006/redis_exporter#prometheus-configuration-to-scrape-multiple-redis-hosts
    # Exposes Redis server performance and operational statistics, including
    # connected clients, memory consumption, keyspace hit/miss statistics,
    # evicted keys, and replication metrics when available.
    - job_name: "banvetau-redis-exporter"
      scrape_interval: 5s
      static_configs:
        - targets: ["host.docker.internal:9121"] # Default Redis Exporter port: 9121
      metrics_path: "/metrics"
```

Start the container and verify in Prometheus localhost:9090:
```bash
docker compose -f docker-compose-dev.yml up
```

![Prometheus Redis Exporter Target](images/prometheus-redis-exporter-target.png)

## Redis Exporter Grafana Dashboard Setup

1. Open Grafana in your browser at **`http://localhost:3000`** (`admin` / `admin`).
2. Click **`+` (Create)** in the top-right corner ➔ **Import dashboard**.
3. Enter the recommended Dashboard ID **`763`** (*MySQL Overview*) and click **Load**.
   * https://grafana.com/grafana/dashboards/763-redis-dashboard-for-prometheus-redis-exporter-1-x/
4. Select your **Prometheus** data source from the dropdown menu and click **Import**.
5. Set the time range (top-right) to **`Last 5 minutes`** and auto-refresh to **`5s`** to monitor.

> **Verification Screenshot (Redis Exporter Dashboard):**  
> ![Redis Exporter Dashboard](images/grafana-redis-exporter-dashboard.png)

## docker command to check connected clients
Open terminal
```bash
docker exec -it pre-event-redis bash
redis-cli info clients
```

```text
# Clients
connected_clients:26
cluster_connections:0
maxclients:10000
client_recent_max_input_buffer:0
client_recent_max_output_buffer:0
blocked_clients:0
tracking_clients:0
pubsub_clients:0
watching_clients:0
clients_in_timeout_table:0
active_clients:1
total_watched_keys:0
total_blocking_keys:0
total_blocking_keys_on_nokey:0
```

connected_clients:26 should be the same as Redis Exporter Dashboard.