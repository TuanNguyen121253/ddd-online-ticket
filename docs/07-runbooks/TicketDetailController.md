# API Flow & Debugging Runbook (`ddd-online-ticket`)

**Purpose:** A practical learning and troubleshooting guide for tracing API requests across DDD modules, verifying data in Redis and MySQL, and resolving Spring Boot startup/runtime errors.

---

## 1. How to Trace a Failing API Request (Top-Down)

When an endpoint (e.g., `GET http://localhost:1122/ticket/1/detail/1`) fails or returns unexpected data, debug it layer by layer in the exact order the request travels:

```text
1. [HTTP / Controller]  ──► Did the request reach TicketDetailController? (Check URL, HTTP status, ResultMessage)
        │
2. [Application / Cache] ──► Did TicketDetailCacheService hit or miss Redis? (Check logs & redis-cli)
        │
3. [Domain / Repository] ──► Did Hibernate run the expected SQL query? (Check show-sql logs)
        │
4. [Infrastructure / DB] ──► Does the table & row actually exist in MySQL? (Check mysql CLI)
```

---

## 2. Layer-by-Layer Verification Commands

### Step A: Verify Redis L2 Cache (`pre-event-redis` on port `6319`)
If the 1st request succeeds from MySQL, the 2nd request must hit Redis without running SQL.

```bash
# List all keys currently stored in Redis
docker exec -it pre-event-redis redis-cli KEYS "*"

# Inspect the cached JSON payload for TicketDetail ID 1
docker exec -it pre-event-redis redis-cli GET "PRO_TICKET:ITEM:1"

# Check key TTL (-1 = never expires, -2 = key missing)
docker exec -it pre-event-redis redis-cli TTL "PRO_TICKET:ITEM:1"

# Delete a key or flush DB to re-test cache miss -> cache hit flow
docker exec -it pre-event-redis redis-cli DEL "PRO_TICKET:ITEM:1"
docker exec -it pre-event-redis redis-cli FLUSHDB
```

### Step B: Verify MySQL Database Data
If an endpoint returns `200 OK` with `"result": null`, check that the table name and row ID exist in MySQL.

```bash
# List all tables in your database (check for duplicate snake_case vs plural tables)
docker exec -it <mysql-container-name> mysql -u root -p -e "USE <your_db_name>; SHOW TABLES;"

# Verify rows inside ticket_detail
docker exec -it <mysql-container-name> mysql -u root -p -e "USE <your_db_name>; SELECT * FROM ticket_detail;"
```
> **Tip:** Enable `spring.jpa.show-sql: true` in `../../ddd-start/src/main/resources/application.yml` during local debugging to see the exact SQL Hibernate executes.

---

## 3. Common Spring Boot & DDD Errors Resolved

| Category | Error Symptom | Root Cause | Solution & File Location |
| :--- | :--- | :--- | :--- |
| **Bean Wiring** | `NoSuchBeanDefinitionException` for `*AppService` or `*Repository` | Missing `@Service` / `@Repository`, or `@SpringBootApplication` not scanning sibling `ddd-*` modules. | Add `@Service` / `@Repository` to `*Impl` classes, and set `@SpringBootApplication(scanBasePackages = "com.ddd")` + `@EnableJpaRepositories(basePackages = "com.ddd")` in `StartApplication.java`. |
| **JDBC Driver** | `Cannot load driver class: com.mysql.cj.jdbc.Driver` | Missing MySQL runtime driver in the persistence module. | Add `com.mysql:mysql-connector-j` (`<scope>runtime</scope>`) to `../../ddd-infrastructure/pom.xml`. |
| **Redisson Init** | `Injection of resource dependencies failed` for `RedissonClient` | Missing `RedissonClient` `@Bean` or wrong Redis host/port/password. | Register `RedissonClient` in `RedissonConfig.java` (`ddd-infrastructure`) matching `127.0.0.1:6319` in `application.yml`. |
| **Redis Write** | `SerializationException: Cannot serialize` on `redisTemplate.set()` | Default `RedisTemplate` uses JDK binary serialization, failing on entities without `Serializable`. | Configure `StringRedisSerializer` (keys) and `Jackson2JsonRedisSerializer` with `JavaTimeModule` (values) in `RedisConfig.java`. |
| **Redis Read** | `InvalidDefinitionException: java.time.LocalDateTime not supported` on 2nd request | `Jackson2JsonRedisSerializer` deserializes JSON into a `LinkedHashMap`, and a plain `new ObjectMapper()` cannot convert `LocalDateTime`. | Reuse a `static final ObjectMapper` registered with `JavaTimeModule` inside `RedisInfrasServiceImpl.getObject()`. |
| **Empty Response** | API returns `"result": null` even with data in SQL script | Row ID doesn't exist, or MySQL skipped updated `database_init.sql` because `../../environment/data/db_data` already existed. | Verify rows via `SELECT * FROM ticket_detail;`. Reset volume or run `INSERT` manually if `database_init.sql` changed after first startup. |
