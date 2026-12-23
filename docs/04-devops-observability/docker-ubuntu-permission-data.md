# Solving Docker Root-Owned Data Folders on Ubuntu

**Environment:** Ubuntu (24.04 / 26.04) + Docker Engine / Docker Compose  
**Affected Path:** `../../environment/data` (MySQL, Redis, Prometheus, Grafana, Kibana volumes)

---

## 1. Problem Description

When running `docker compose -f environment/docker.yml up -d` on Ubuntu, newly auto-created bind-mount folders inside `../../environment/data` (such as `db_data`, `redis_data`, `prometheus_data`, and `grafana_data`) appear **locked** in the file manager and IDE, throwing `Permission denied` errors when your normal user tries to modify, clean, or reset them.

### Root Cause
1. By default, the Docker daemon (`dockerd`) runs as the **`root` user (UID 0)** on Ubuntu.
2. When Docker Compose mounts a host path (`./data/prometheus_data:/prometheus`) that **does not yet exist** on your host machine, the Docker daemon creates that directory on disk as **`root:root`**.
3. Containers that write files internally as `root` (or service UIDs like `999` for MySQL/Redis or `472` for Grafana) inherit that ownership on the host filesystem, locking out your regular Ubuntu user (`UID 1000`).

---

## 2. Immediate Fix: Unlock Existing Folders

To reclaim ownership of an already-locked `../../environment/data` folder, run `chown` recursively using your current Ubuntu user and primary group:

```bash
sudo chown -R USER:USER environment/data
```

---

## 3. Permanent Prevention Strategies (Multi-Tool Stack)

When scaling `environment/docker.yml` with multiple observability and storage tools (MySQL, Redis, Prometheus, Grafana, MySQL Exporter, Kibana), use one of the following two strategies to prevent root-ownership locks permanently.

### Strategy A: Pre-Create Host Directories + Set Container `user:` (Bind Mounts)
If you want persistent data stored visibly inside `../../environment/data`:

1. **Pre-create all tool directories as your normal Ubuntu user *before* running `docker compose up`:**
   When a host directory already exists before Docker starts, Docker preserves its existing user ownership instead of creating it as `root`.
   ```bash
   mkdir -p environment/data/{db_data,redis_data,prometheus_data,grafana_data}
   ```

if prometheus_data already created, use below command
```bash
sudo chown -R 1000:1000 environment/data/prometheus_data
```

2. **Run containers under your host user ID (`UID 1000` / `GID 1000`) in `environment/docker.yml`:**
   Services like Prometheus, Grafana, and Redis support running under non-root host UIDs cleanly:
   ```yaml
   services:
     prometheus:
       image: prom/prometheus:latest
       user: "UID:-1000:{GID:-1000}"
       volumes:
         - ./data/prometheus_data:/prometheus

     grafana:
       image: grafana/grafana:latest
       user: "UID:-1000:{GID:-1000}"
       volumes:
         - ./data/grafana_data:/var/lib/grafana
   ```
   > **Exception for MySQL:** Do **not** add `user: "1000:1000"` to the `mysql` service, as the official MySQL entrypoint script must start as `root` to initialize system tables before stepping down to its internal `mysql` user. Rely on `mkdir -p environment/data/db_data` beforehand instead.

3. **Ensure Git ignores all runtime volume data:**
   Keep `../../environment/data` listed in `.gitignore` so binary database and time-series files are never tracked by Git.

---

### Strategy B: Use Docker Named Volumes (Recommended for Zero Permission Issues)
If you do not need to inspect raw binary files directly inside `../../environment/data`, let Docker manage persistence internally via **Named Volumes**:

```yaml
services:
  mysql:
    image: mysql:8.0
    volumes:
      - mysql_data:/var/lib/mysql
      - ./mysql/init:/docker-entrypoint-initdb.d

  redis:
    image: redis:latest
    volumes:
      - redis_data:/data

  prometheus:
    image: prom/prometheus:latest
    volumes:
      - prometheus_data:/prometheus

  grafana:
    image: grafana/grafana:latest
    volumes:
      - grafana_data:/var/lib/grafana

volumes:
  mysql_data:
  redis_data:
  prometheus_data:
  grafana_data:
```

**Advantages of Named Volumes:**
* Never creates `root`-owned folders inside your project workspace.
* Prevents IntelliJ IDEA from indexing heavy database/WAL files.
* Easy to wipe and reset cleanly with `docker compose -f environment/docker.yml down -v`.
