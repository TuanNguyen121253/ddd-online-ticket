# Setting Up `mysqld_exporter` v0.21.0 (Project-Relative Setup)

## 1. How Volume Mounting Works (Option B: Project-Relative)

In **Option B**, your `.my.cnf` configuration file lives inside a subfolder (`./mysqld-exporter/`) right next to your `docker-compose-dev.yml` file. Docker mounts this relative host file directly to `/.my.cnf` inside the container.

```mermaid
flowchart LR
    subgraph Host["Ubuntu 26.04 Project Folder (Where docker-compose-dev.yml lives)"]
        H1["./mysqld-exporter/.my.cnf<br/>(Relative to Compose file)<br/>Owner: UID 65534 | Mode: 600"]
    end

    subgraph Container["Docker Container: mysqld-exporter (v0.21.0)"]
        C1["/.my.cnf<br/>(Read-Only Bind Mount :ro)"]
        C2["mysqld_exporter Process<br/>(Runs as nobody / UID 65534)<br/>Flag: --config.my-cnf=/.my.cnf"]
        C1 -->|"Reads DB credentials"| C2
    end

    H1 ==>|"Docker Volume Mount<br/>./mysqld-exporter/.my.cnf : /.my.cnf : ro"| C1

    style Host fill:#1e293b,stroke:#38bdf8,stroke-width:2px,color:#f8fafc
    style Container fill:#0f172a,stroke:#10b981,stroke-width:2px,color:#f8fafc
```

### Why `/.my.cnf` (Container Root) Is Recommended
1. **Built-in Default:** Inside `mysqld_exporter`, the container runs as `nobody` whose home directory is `/`. Mounting to `/.my.cnf` matches the binary's native default (`~/.my.cnf`).
2. **Host Isolation:** Mounting to `/.my.cnf` only places the file at `/` *inside the container*. Your Ubuntu 26.04 `/` and `/home` directories remain untouched.
3. **Minimal Base Image:** `prom/mysqld-exporter:v0.21.0` does not contain `/etc/mysql/`, so mounting straight to `/.my.cnf` avoids creating unnecessary folders inside the container.

---

## 2. Why `DATA_SOURCE_NAME` Is Not Used & Avoiding Permission Errors

* **`DATA_SOURCE_NAME` was removed in v0.15.0:** In v0.21.0, `DATA_SOURCE_NAME` is completely ignored for security reasons (environment variables leak passwords in `docker inspect`). Always use `.my.cnf`.
* **Ubuntu 26.04 Permission Fix (`UID 65534`):** The `mysqld_exporter` container runs as `nobody` (`UID 65534`). Setting ownership of `./mysqld-exporter/.my.cnf` to `65534:65534` with `600` permissions allows the container to read it while protecting your password from other local users.
* **Git Safety Reminder:** Remember to add `mysqld-exporter/.my.cnf` to your `../../.gitignore` file so you never commit database passwords to version control.

---

## 3. Step-by-Step Host Setup (Option B)

Run these commands inside the **exact same folder** where your `docker-compose-dev.yml` file is located:

```bash
# 1. Create the subfolder next to docker-compose-dev.yml
mkdir -p ./mysqld-exporter

# 2. Create .my.cnf with your MySQL credentials
cat <<EOF > ./mysqld-exporter/.my.cnf
[client]
user=exporter
password=your_strong_password
host=host.docker.internal
port=3306
EOF

# 3. Assign ownership to container UID 65534 (nobody) and restrict permissions
sudo chown 65534:65534 ./mysqld-exporter/.my.cnf
sudo chmod 600 ./mysqld-exporter/.my.cnf
```

> **Note on `host=`:**
> * Keep `host=host.docker.internal` if MySQL runs natively on your Ubuntu 26.04 machine.
> * Change to `host=mysql` (the service name) if MySQL runs in the same Docker Compose network.

---

## 4. `docker-compose-dev.yml` Configuration (v0.21.0)

```yaml
services:
  mysqld-exporter:
    image: prom/mysqld-exporter:v0.21.0
    container_name: mysqld-exporter
    ports:
      - "9104:9104"

    # Maps 'host.docker.internal' inside the container to your Ubuntu 26.04 host's bridge IP.
    # Required on Linux so the container can reach MySQL running natively on the host machine.
    # (Remove this block if MySQL runs in another container on the same Docker network.)
    extra_hosts:
      - "host.docker.internal:host-gateway"

    # Binds the relative host file (left of ':') to the container's root path (right of ':').
    # - Source (./mysqld-exporter/.my.cnf): Path relative to this docker-compose-dev.yml file.
    # - Target (/.my.cnf): Default path where mysqld_exporter reads credentials inside the container.
    # - ':ro' (Read-Only): Prevents the container from modifying your host configuration file.
    volumes:
      - ./mysqld-exporter/.my.cnf:/.my.cnf:ro

    command:
      - "--config.my-cnf=/.my.cnf"
      - "--collect.info_schema.tables"
      - "--collect.info_schema.tables.databases=*"
      - "--collect.perf_schema.eventsstatements.exclude_schemas=sys"
    restart: unless-stopped
```

Start the container and verify connectivity:
```bash
docker compose -f docker-compose-dev.yml up -d
curl -s http://localhost:9104/metrics | grep -E "mysql_up|mysql_exporter_build_info"
```

| Output | Meaning | What It Tells You |
| :--- | :--- | :--- |
| **`mysql_up 1`** | **Up / Healthy (`true`)** | `mysqld_exporter` logged in using your `.my.cnf` credentials, pinged MySQL, and can scrape metrics normally. |
| **`mysql_up 0`** | **Down / Failed (`false`)** | `mysqld_exporter` is running, **but** it could not reach or authenticate with MySQL (e.g., wrong password, wrong host IP, firewall block, or MySQL stopped). |

---

## 5. Table & Schema Filtering (`--ignore-tables` vs. `mysqld_exporter` Flags)

`--ignore-tables` is a **`mysqldump` backup flag**, not an official `mysqld_exporter` flag. In **`mysqld_exporter` v0.21.0**, use collector flags to control which schemas/tables are scraped:

| Flag | Purpose & Example |
| :--- | :--- |
| **`--collect.info_schema.tables.databases`** | Comma-separated list of **databases to include** (default `*`).<br>Example: `--collect.info_schema.tables.databases=app_db,billing_db` |
| **`--collect.perf_schema.eventsstatements.exclude_schemas`** | Comma-separated list of **schemas to exclude** from statement digest metrics.<br>Example: `--collect.perf_schema.eventsstatements.exclude_schemas=sys,staging_db` |
| **`--no-collect.info_schema.tables`** | Disables per-table metrics completely to prevent high memory usage. |
| **`--collect.info_schema.schema_size`** | Collects total size **per schema** instead of per table (lightweight alternative). |

### Recommended Schemas/Tables to Exclude
1. **System Schemas (`mysql`, `information_schema`, `performance_schema`, `sys`):** Internal metadata views add unnecessary query load on MySQL.
2. **High-Churn Audit, Log, & Queue Tables (`audit_logs`, `sessions`, `jobs`):** Rapid row changes slow down `information_schema` scans and create noisy Prometheus series.
3. **Databases with 5,000+ Tables:** Per-table scraping causes Prometheus cardinality spikes; disable `--collect.info_schema.tables` and use `--collect.info_schema.schema_size` instead.

mysqld-exporter-v0.21.0-setup.md
Displaying mysqld-exporter-v0.21.0-setup.md.

## 6. Grafana Dashboard Setup (MySQL Metrics)

1. Open Grafana in your browser at **`http://localhost:3000`** (`admin` / `admin`).
2. Click **`+` (Create)** in the top-right corner ➔ **Import dashboard**.
3. Enter the recommended Dashboard ID **`7362`** (*MySQL Overview*) and click **Load**.
   *(Alternative: **`14057`** if you prefer a more compact overview layout.)*
4. Select your **Prometheus** data source from the dropdown menu and click **Import**.
5. Set the time range (top-right) to **`Last 5 minutes`** and auto-refresh to **`5s`** to monitor live MySQL connections, QPS (queries per second), InnoDB buffer pool usage, and slow queries.

> **Verification Screenshot (MySQL Overview Dashboard):**  
> ![MySQL Overview Dashboard](images/grafana-mysql-overview.png)
