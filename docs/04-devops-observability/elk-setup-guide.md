# Centralized Logging with ELK Stack (`v1.3.0`)

**Scope:** Elasticsearch `7.17.25`, Logstash `7.17.25`, Kibana `7.17.25` in `environment/docker-compose-dev.yml`, and `LogstashTcpSocketAppender` in `ddd-start/src/main/resources/logback-spring.xml`.

---

## 1. Why ELK Is Needed in `ddd-online-ticket`

1. **Multi-Instance Log Aggregation:** Local files (`app.log`) or IntelliJ console logs only show one JVM instance. When running multiple `ddd-online-ticket` instances behind a load balancer, ELK centralizes all logs in one searchable store.
2. **Structured JSON Querying (`mv_*` Schema):** `LoggingEventCompositeJsonEncoder` emits structured JSON fields (`@timestamp`, `mv_date`, `mv_ip`, `mv_thread`, `mv_traceId`, `mv_level`, `mv_logger`, `mv_message`), enabling instant filtering in Kibana by trace ID, log level, or message without manual `grep` commands.
3. **Zero Local Disk Log Overhead:** Because `LogstashTcpSocketAppender` ships JSON log events directly over TCP (`localhost:5044`) to Logstash, `logging.file.name: app.log` in `application.yml` can remain commented out (disabled) while ELK is active, avoiding local disk file I/O contention.

---

## 2. Architecture & Port Mapping

```text
Spring Boot (ddd-start: logback-spring.xml)
   │ TCP JSON lines (localhost:5044)
   ▼
Logstash (pre-event-logstash, container :5044 -> host :5044)
   │ HTTP Bulk Index (http://elasticsearch:9200, ecs_compatibility => disabled)
   ▼
Elasticsearch (pre-event-elasticsearch, :9200, index: pre-ticket-YYYY.MM.DD)
   ▲
   │ Query & Visualize
Kibana (pre-event-kibana, http://localhost:5601)
```

| Service | Container Name | Host Ports | Storage / Config |
| :--- | :--- | :--- | :--- |
| **Elasticsearch** | `pre-event-elasticsearch` | `9200` (HTTP), `9300` (Transport) | Named volume `elasticsearch_data` + `./elk/elasticsearch.yml` (`read_only: true`, `create_host_path: false`) |
| **Logstash** | `pre-event-logstash` | `5044` (TCP JSON input), `5033:5000/tcp`, `5022:5000/udp`, `9600` (API) | Named volume `logstash_data` + `./elk/logstash.yml` & `./elk/pipeline` (`read_only: true`, `create_host_path: false`) |
| **Kibana** | `pre-event-kibana` | `5601` (Web UI) | `./elk/kibana.yml` (`read_only: true`, `create_host_path: false`; stateless, stores saved objects in Elasticsearch) |

### Key Configuration Highlights
* **`environment/elk/elasticsearch.yml`:** Single-node discovery (`discovery.type: single-node`), `xpack.security.enabled: false` for local development, and `cluster.routing.allocation.disk.threshold_enabled: false` (with `200mb–500mb` low-disk watermarks) so local laptop disk usage never locks indices into read-only mode.
* **`environment/elk/pipeline/logstash.conf`:** Listens on TCP `0.0.0.0:5044` with `codec => json_lines` and indexes directly to `pre-ticket-%{+YYYY.MM.dd}` with `ecs_compatibility => disabled`.
* **`ddd-start/src/main/resources/logback-spring.xml`:** Routes `INFO+` logs simultaneously to `LOG_STASH` (`localhost:5044` JSON) and `CONSOLE` (pipe-delimited IntelliJ output).

---

## 3. Setup & Verification Steps

### Step 1: Ensure Config File Permissions on Ubuntu
`environment/docker-compose-dev.yml` sets `create_host_path: false` on all ELK bind mounts so Docker Compose fails fast if any config file is missing instead of creating an empty root-owned directory. Ensure the config files are world-readable (`644`) so `UID 1000` inside the containers can read them:

```bash
chmod 644 environment/elk/elasticsearch.yml environment/elk/logstash.yml environment/elk/kibana.yml environment/elk/pipeline/logstash.conf
```

### Step 2: Start ELK Containers
Named volumes (`elasticsearch_data`, `logstash_data`) are initialized automatically by Docker with `UID 1000` ownership, avoiding Ubuntu root bind-mount permission errors:

```bash
docker compose -f environment/docker-compose-dev.yml up -d elasticsearch logstash kibana
```

### Step 3: Verify Cluster Health & Kibana Index Pattern
1. Check Elasticsearch health:
   ```bash
   curl -s http://localhost:9200/_cluster/health | jq
   ```
2. Start `StartApplication` in IntelliJ IDEA (`ddd-start` with `logback-spring.xml` active and `logging.file.name: app.log` left commented out in `application.yml`).
3. Verify the `pre-ticket-*` index appears in Elasticsearch:
   ```bash
   curl -s "http://localhost:9200/_cat/indices?v"
   ```
4. Open Kibana at `http://localhost:5601` ➔ **Stack Management** ➔ **Index Patterns** ➔ Create pattern `pre-ticket-*` with `@timestamp` as the time filter, then view live logs (`mv_date`, `mv_level`, `mv_traceId`, `mv_logger`, `mv_message`) under **Analytics ➔ Discover**.
