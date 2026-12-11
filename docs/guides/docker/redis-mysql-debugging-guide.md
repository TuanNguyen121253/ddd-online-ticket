# Redis L2 Cache & MySQL Verification & Troubleshooting Guide

**Purpose:** Learning and debugging reference for verifying Layer 2 (L2) Redis cache hits, inspecting MySQL persistence data in Docker, and resolving common Spring Boot + Redisson + Jackson integration errors.

---

## 1. Inspecting Redis L2 Cache Data (Docker)

Your Redis container (`pre-event-redis`) runs internally on port `6379` and is mapped to host port `6319`.

### Useful `redis-cli` Commands
Run these directly from your terminal without needing a GUI tool:

```bash
# 1. List all cached keys currently stored in Redis
docker exec -it pre-event-redis redis-cli KEYS "*"

# 2. Inspect the JSON value of a specific TicketDetail key
docker exec -it pre-event-redis redis-cli GET "PRO_TICKET:ITEM:1"

# 3. Check remaining Time-To-Live (TTL) in seconds (-1 = no expiration, -2 = key does not exist)
docker exec -it pre-event-redis redis-cli TTL "PRO_TICKET:ITEM:1"

# 4. Delete a single key to force a cache miss on the next request
docker exec -it pre-event-redis redis-cli DEL "PRO_TICKET:ITEM:1"

# 5. Clear all keys in the current Redis database (useful when resetting tests)
docker exec -it pre-event-redis redis-cli FLUSHDB
```

### How to Verify End-to-End L2 Cache Flow
1. Clear Redis (`FLUSHDB`) and call `GET http://localhost:1122/ticket/1/detail/1`.
2. **1st Request:** Console logs show a cache miss, executes a MySQL `SELECT` query, and writes `PRO_TICKET:ITEM:1` into Redis.
3. **2nd Request:** Console logs show `Redis CACHE Hit 1, ...` and **zero SQL queries** are executed against MySQL.

---

## 2. Inspecting MySQL Database Data (Docker)

When an endpoint returns `null` or empty data despite a valid HTTP `200` response, verify the schema and seed data directly inside the MySQL container.

### Useful `mysql` CLI Commands

```bash
# 1. Open an interactive MySQL shell inside the container
docker exec -it <mysql-container-name> mysql -u root -p

# 2. One-liner to list all databases
docker exec -it <mysql-container-name> mysql -u root -p -e "SHOW DATABASES;"

# 3. One-liner to list all tables in your ticket database
docker exec -it <mysql-container-name> mysql -u root -p -e "USE <your_db_name>; SHOW TABLES;"

# 4. Query the ticket_detail table to confirm IDs and values exist
docker exec -it <mysql-container-name> mysql -u root -p -e "USE <your_db_name>; SELECT * FROM ticket_detail;"
```

> **Important Docker Volume Note:** MySQL only executes `environment/mysql/init/database_init.sql` the **very first time** the data volume (`../../../environment/data/db_data`) is initialized. If you edit `database_init.sql` later, you must either run the SQL manually or delete `environment/data/db_data` and recreate the container (`docker compose -f environment/docker.yml up -d --force-recreate`).

---

## 3. Troubleshooting Log: Errors Encountered & How to Fix Them

Below is the complete log of startup and runtime errors resolved while wiring `GET /ticket/{activityId}/detail/{id}` across DDD modules:

| # | Error Message | Root Cause | Where to Look & How to Fix |
| :--- | :--- | :--- | :--- |
| **1** | `Cannot load driver class: com.mysql.cj.jdbc.Driver` | Missing MySQL JDBC driver on the runtime classpath. | Add `com.mysql:mysql-connector-j` (`<scope>runtime</scope>`) to **`infrastructure/pom.xml`** and reload Maven/Gradle. |
| **2** | `Field ... required a bean of type '...AppService' / '...Repository' that could not be found` | Missing Spring stereotype annotation (`@Service` / `@Repository`) or `@SpringBootApplication` not scanning sibling DDD modules. | Ensure implementations have `@Service` or `@Repository`, and annotate `StartApplication` with `@SpringBootApplication(scanBasePackages = "com.ddd")` and `@EnableJpaRepositories(basePackages = "com.ddd")`. |
| **3** | `redisDistributedLockerImpl: Injection of resource dependencies failed` | `RedissonClient` bean was missing or failed to connect/authenticate with Docker Redis. | Create **`RedissonConfig.java`** (`@Configuration`) in `infrastructure` registering `@Bean(destroyMethod = "shutdown") RedissonClient`. Ensure host (`127.0.0.1`), port (`6319`), and password match `environment/docker.yml`. |
| **4** | `SerializationException: Cannot serialize` (on `RedisTemplate.set`) | Default `RedisTemplate` uses `JdkSerializationRedisSerializer`, which fails on entities not implementing `Serializable`. | Create **`RedisConfig.java`** in `infrastructure` configuring `StringRedisSerializer` for keys and `Jackson2JsonRedisSerializer` (with `JavaTimeModule`) for values. |
| **5** | `InvalidDefinitionException: Java 8 date/time type java.time.LocalDateTime not supported by default` (on 2nd request cache hit) | `Jackson2JsonRedisSerializer` deserializes JSON into a `LinkedHashMap`, and a plain `new ObjectMapper()` inside `getObject()` cannot convert `LocalDateTime` fields (e.g., `saleStartTime`). | In **`RedisInfrasServiceImpl.java`**, reuse a `static final ObjectMapper` configured with `.registerModule(new JavaTimeModule())` and `.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)`. |
| **6** | Endpoint returns `null` from MySQL even though SQL init script ran | Either the requested `id` does not exist in the table, or Hibernate mapped `@Entity` to a different table name than the SQL script. | Enable `spring.jpa.show-sql: true` in **`application.yml`**, run `SHOW TABLES;` in MySQL to check for duplicate tables, and verify `@Table(name = "...")` on `TicketDetail.java`. |

---

## 4. Known Edge Case to Handle Next: Cache Penetration

Currently, `TicketDetailCacheService.getTicketDetailL2Cache(Long id)` only writes to Redis when `Objects.nonNull(ticketDetail)`.
* **Risk:** If a client repeatedly requests a non-existent ID (e.g., `/ticket/1/detail/999999`), Redis will always miss and every request will hit MySQL.
* **Next Step:** Cache an empty/null marker object with a short TTL (e.g., 30–60 seconds) when the database returns `null`, and guard cache rebuilds with `RedisDistributedService` (`RLock`) to prevent cache stampedes under high concurrency.
