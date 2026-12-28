# Multi-Instance Deployment & Nginx Round-Robin Load Balancing

**Audience:** Developers & SREs  
**Scope:** Configuring `spring-boot-maven-plugin` in `ddd-start/pom.xml`, building the executable fat JAR via IntelliJ IDEA's Maven UI (`clean` + `install` from root), running two Spring Boot instances on ports `2233` and `2244`, configuring Nginx round-robin load balancing on port `8088`, and verifying alternating traffic (`2233` ➔ `2244` ➔ `2233` ➔ `2244`).  
**Goal:** Establish a multi-node runtime environment to observe and solve **high-consistency challenges** (such as cross-instance Guava L1 cache staleness).

---

## 1. Prerequisites

1. **Backing Infrastructure Running:** Ensure MySQL (`3316`), Redis (`6319`), and optional ELK (`5044` / `5601`) are running:
   ```bash
   docker compose -f environment/docker-compose-dev.yml up -d
   ```
2. **Nginx Installed on Ubuntu (`apt`):**
   ```bash
   sudo apt update && sudo apt install -y nginx
   nginx -v
   ```
   ```test
   nginx version: nginx/1.28.3 (Ubuntu)
   ```

3. **Executable JAR Plugin Configured in `ddd-start/pom.xml`:**
   Ensure `ddd-start/pom.xml` includes `spring-boot-maven-plugin` with `<goal>repackage</goal>` so Maven builds a runnable fat JAR (`~50+ MB`) instead of a thin library JAR:
   ```xml
   <build>
       <plugins>
           <plugin>
               <groupId>org.springframework.boot</groupId>
               <artifactId>spring-boot-maven-plugin</artifactId>
               <configuration>
                   <mainClass>com.ddd.StartApplication</mainClass>
               </configuration>
               <executions>
                   <execution>
                       <goals>
                           <goal>repackage</goal>
                       </goals>
                   </execution>
               </executions>
           </plugin>
       </plugins>
   </build>
   ```
4. **Stop Single-Instance IntelliJ Process:** Stop the `Java DDD Online Ticket` process on port `1122` if running, so ports `2233` and `2244` are dedicated to your two JAR instances.

---

## 2. Step 1: Clean & Install/Package the Executable JAR (`ddd-online-ticket (root)`)

> **Important Multi-Module Rule:** Always run `clean` and `install` from the **parent project `ddd-online-ticket (root)`** (not `ddd-start` alone). Running `install` builds `ddd-domain`, `ddd-infrastructure`, `ddd-application`, and `ddd-controller` in dependency order and updates their JARs in `~/.m2` before `ddd-start` packages them—preventing stale `404 Not Found` errors on newly added endpoints.

### Primary Workflow: IntelliJ IDEA Maven Tool Window UI
*(Recommended when `mvn` is not installed globally on Ubuntu.)*

1. Open the **Maven** tool window on the right sidebar of IntelliJ IDEA.
2. Expand the root project **`ddd-online-ticket (root)`** ➔ **Lifecycle**.
3. **Remove Old `target/` Directories (`clean`):**
   * Double-click **`clean`** in the Lifecycle list to delete stale `target/` folders across all 5 modules.

![IntelliJ Maven UI Clean Root, Removing Target Directories](./images/mvn-root-clean.png)

*(Save your IntelliJ Maven `clean` screenshot as `docs/04-devops-observability/images/mvn-clean-target.png`.)*

4. **Build Submodules & Package Executable JAR (`install`):**
   * *(Optional)* Click the **Toggle 'Skip Tests' Mode** icon in the Maven toolbar to skip tests (`-DskipTests`).
   * Double-click **`install`** in the Lifecycle list to compile all modules, install updated submodule JARs, and repackage `ddd-start/target/ddd-start-1.0-SNAPSHOT.jar`.

![IntelliJ Maven UI Package Root, Creating Executable JAR](./images/mvn-root-install.png)

*(Save your IntelliJ Maven `install`/`package` screenshot as `docs/04-devops-observability/images/mvn-package-target.png`.)*

### Optional Alternative: Terminal `mvn` CLI (If Installed on Ubuntu)
If Maven is installed (`sudo apt install maven` or via SDKMAN!), run the same two steps from the repository root:
```bash
mvn clean
mvn install -DskipTests
```

### Verify the Repackaged Executable JAR
Check that `ddd-start/target/ddd-start-1.0-SNAPSHOT.jar` is `~50+ MB` (and `ddd-start-1.0-SNAPSHOT.jar.original` is `~10 KB`):
```bash
ls -lh ddd-start/target/ddd-start-*.jar*
```

---

## 3. Step 2: Start Two Application Instances (`2233` & `2244`)

Open **two separate terminal windows** at the repository root (`ddd-online-ticket/`). Pass `--server.port=<PORT>` on the command line so each JVM binds to its own port while sharing the same MySQL (`3316`) and Redis (`6319`) instances.

### Terminal 1 (`server-port-2233`)
```bash
java -jar ddd-start/target/ddd-start-1.0-SNAPSHOT.jar --server.port=2233
```

### Terminal 2 (`server-port-2244`)
```bash
java -jar ddd-start/target/ddd-start-1.0-SNAPSHOT.jar --server.port=2244
```

### Verify Both Instances Are Healthy & Endpoints Are Registered
```bash
curl -s http://localhost:2233/actuator/health | jq .status
curl -s http://localhost:2244/actuator/health | jq .status
```

```text
"UP"
"UP"
```

```# Verify /ticket/l1-l2-cache/{ticketId}/detail/{detailId} is registered
curl -s http://localhost:2233/actuator/mappings | jq '.. | objects | select(has("predicate")) | .predicate' | grep detail
```

---

## 4. Step 3: Configure Nginx Round-Robin Load Balancer

Nginx defaults to the **Round-Robin** load-balancing algorithm whenever multiple `server` entries are listed inside an `upstream` block without extra weights or directives.

### 4.1 Create Nginx Site Configuration
Create `/etc/nginx/conf.d/ddd-online-ticket.conf`:

```bash
sudo tee /etc/nginx/conf.d/ddd-online-ticket.conf > /dev/null <<'EOF'
upstream ticket_backend {
    # Default algorithm: Round-Robin (alternates evenly: 2233 -> 2244 -> 2233 -> 2244)
    server 127.0.0.1:2233;
    server 127.0.0.1:2244;
}

server {
    listen 8088;
    server_name localhost;

    location / {
        proxy_pass http://ticket_backend;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
EOF
```

*(Note: Port `8088` is used above so it never conflicts with default Nginx port `80` or Prometheus `9090`. If you prefer port `80`, replace `listen 8088;` with `listen 80;` and disable `/etc/nginx/sites-enabled/default`.)*

### 4.2 Test Syntax & Reload Nginx
```bash
sudo nginx -t
sudo systemctl reload nginx
```

---

## 5. Step 4: Verify Round-Robin Routing (`2233` ➔ `2244` ➔ `2233` ➔ `2244`)

Open a **3rd client terminal** (do not run inside the `2233` or `2244` server terminals) and send **4 sequential requests** through Nginx (`http://localhost:8088/ticket/l1-l2-cache/1/detail/1`):

```bash
for i in 1 2 3 4; do
  echo "=== Request #$i ==="
  curl -s http://localhost:8088/ticket/l1-l2-cache/1/detail/1 | jq .
done
```

### Expected Log Behavior Across Terminals / Kibana
* **Request #1** ➔ Routed to **`server-port-2233`** (L1 miss ➔ L2 miss/hit ➔ populates port `2233` Guava L1 cache).
* **Request #2** ➔ Routed to **`server-port-2244`** (L1 miss on port `2244`'s separate JVM heap ➔ reads from Redis L2 ➔ populates port `2244` Guava L1 cache).
* **Request #3** ➔ Routed to **`server-port-2233`** (L1 hit in port `2233` memory).
* **Request #4** ➔ Routed to **`server-port-2244`** (L1 hit in port `2244` memory).

---

## 6. Troubleshooting

### 6.1 `no main manifest attribute, in ddd-start/target/ddd-start-1.0-SNAPSHOT.jar`
* **Cause:** `ddd-start/pom.xml` did not configure `spring-boot-maven-plugin` (`repackage` goal), so Maven built a plain library JAR (`~10 KB`) without `Main-Class` / `Start-Class` in `META-INF/MANIFEST.MF`.
* **Fix:**
  1. Ensure `ddd-start/pom.xml` includes `spring-boot-maven-plugin` with `<mainClass>com.ddd.StartApplication</mainClass>` and `<goal>repackage</goal>` (see Section 1, Step 3).
  2. Click **Reload All Maven Projects** in IntelliJ's Maven tool window, then run **`ddd-online-ticket (root)` ➔ Lifecycle ➔ `clean`** followed by **`install`**.
  3. Confirm `ddd-start/target/ddd-start-1.0-SNAPSHOT.jar` is `~50+ MB` before running `java -jar`.

### 6.2 `404 Not Found` on `/ticket/l1-l2-cache/1/detail/1` After Starting JAR
* **Cause:** `package` was run only on `ddd-start` without running `install` on the parent project `ddd-online-ticket (root)`, causing `ddd-start` to embed an older `ddd-controller-1.0-SNAPSHOT.jar` from `~/.m2` that lacked the new endpoint.
* **Fix:**
  1. Stop both running JAR instances (`Ctrl + C`).
  2. In IntelliJ's Maven tool window, expand **`ddd-online-ticket (root)` ➔ Lifecycle**, run **`clean`**, then run **`install`** so all updated submodules (`ddd-controller`, `ddd-application`, `ddd-infrastructure`, `ddd-domain`) are built and packaged into `ddd-start`.
  3. Restart both JAR terminals (`--server.port=2233` and `--server.port=2244`) and confirm `/ticket/l1-l2-cache/{ticketId}/detail/{detailId}` appears in `/actuator/mappings`.

### 6.3 `Command 'mvn' not found` in Ubuntu Terminal
* **Cause:** Maven is bundled inside IntelliJ IDEA, not installed globally on Ubuntu's `PATH`.
* **Fix:** Use IntelliJ IDEA's **Maven tool window (`Lifecycle -> clean` / `install`)** as shown in Section 2, or install Maven globally with `sudo apt update && sudo apt install -y maven`.

---

## 7. Why This Exposes the High-Consistency Problem

With two instances (`2233` and `2244`) each holding an independent **Guava L1 cache** (`expireAfterWrite = 10 minutes`), updating a ticket in MySQL or Redis L2 leaves **stale data in one or both L1 caches** until the 10-minute TTL expires—motivating the next consistency pattern (such as **Redis Pub/Sub cache invalidation**).
