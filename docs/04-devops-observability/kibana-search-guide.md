# Querying Logs in Kibana: Discover vs. Dev Tools

**Scope:** Searching Spring Boot JSON logs shipped via `logback-spring.xml` (`LogstashTcpSocketAppender` ➔ Logstash `:5044` ➔ Elasticsearch `pre-ticket-*` index) in Kibana (`http://localhost:5601`).

---

## 1. How Java Log Statements Map to Elasticsearch Fields

Given a Java log statement inside `TicketDetailDomainServiceImpl`:

```java
public TicketDetail getTicketDetailById(Long ticketId) {
    log.info("Warning Get TicketDetail from database");
    return ticketDetailRepository.findById(ticketId).orElse(null);
}
```

`LoggingEventCompositeJsonEncoder` in `ddd-start/src/main/resources/logback-spring.xml` maps each part of that log event to the custom `mv_*` JSON schema:

| JSON Field | Logback Pattern | Example Value |
| :--- | :--- | :--- |
| **`mv_message`** | `%message` | `"Warning Get TicketDetail from database"` |
| **`mv_logger`** | `%logger{40}` | `"c.d.d.s.i.TicketDetailDomainServiceImpl"` |
| **`mv_level`** | `%level` | `"INFO"` |
| **`mv_thread`** | `%thread` | `"tomcat-handler-1"` (or `"http-nio-1122-exec-1"`) |
| **`mv_traceId`** | `%X{traceId}` | MDC trace ID (empty `""` if not set) |
| **`mv_date`** | `%d{yyyy-MM-dd HH:mm:ss:SSS}` | `"2026-12-28 10:58:00:123"` |
| **`mv_ip`** | Static/configured host IP | `"111.222.333.444"` |
| **`@timestamp`** | UTC ISO-8601 timestamp | `"2026-12-28T03:58:00.123Z"` |

---

## 2. Searching in Kibana Discover (Visual Log Exploration)

1. Open Kibana at `http://localhost:5601` ➔ **Analytics ➔ Discover**.
2. Select the **`pre-ticket-*`** index pattern in the top-left dropdown and set the time picker (e.g., *Last 15 minutes*).
3. In the KQL (Kibana Query Language) search bar at the top, query `mv_message`:
   * **Exact phrase match (recommended):**
     ```kql
     mv_message : "Warning Get TicketDetail from database"
     ```
   * **Combine with logger class or log level:**
     ```kql
     mv_message : "Warning Get TicketDetail from database" and mv_level : "INFO"
     ```
   * **Filter by `mv_logger` (class name):**
     ```kql
     mv_logger : *TicketDetailDomainServiceImpl*
     ```

![Kibana Discover Search](./images/kibana-discover-ticket-detail-db-warning.png)

---

## 3. Searching in Kibana Dev Tools (Raw Elasticsearch DSL Queries)

1. Open Kibana at `http://localhost:5601` ➔ **Management ➔ Dev Tools** (Console).
2. Run a `GET` search query directly against the `pre-ticket-*` index using Elasticsearch Query DSL:

```json
GET /pre-ticket-*/_search
{
  "query": {
    "match_phrase": {
      "mv_message": "Warning Get TicketDetail from database"
    }
  },
  "sort": [
    {
      "@timestamp": {
        "order": "desc"
      }
    }
  ]
}
```

* **Alternative (`match` vs. `match_phrase`):**
  * Use **`match_phrase`** when you want all words to appear together in exact order (`"Warning Get TicketDetail from database"`).
  * Use **`match`** when you want documents containing any/all of the words regardless of order:
    ```json
    GET /pre-ticket-*/_search
    {
      "query": {
        "match": {
          "mv_message": "Warning Get TicketDetail from database"
        }
      }
    }
    ```

![Kibana Dev Tools Search](./images/kibana-devtools-ticket-detail-db-warning.png)

---

## 4. When to Use Discover vs. Dev Tools

| Use Case | Use **Kibana Discover** | Use **Kibana Dev Tools** |
| :--- | :--- | :--- |
| **Live tailing & visual debugging** | **Best** — interactive timeline histogram, quick time-range picker, and one-click field filtering in the left sidebar | Not ideal — requires manually re-running JSON requests |
| **Filtering by fields (`mv_level`, `mv_logger`, `mv_message`)** | **Best** — simple KQL syntax (`mv_message : "..."`) with autocomplete | Verbose JSON DSL boilerplate |
| **Inspecting raw `_source`, `_index`, `score`, or mappings** | Shows formatted table/JSON per document, hides index metadata | **Best** — returns full Elasticsearch JSON response (`took`, `hits.total`, `_index`, `_score`) and lets you run `GET /pre-ticket-*/_mapping` |
| **Complex aggregations, regex, or index admin** | Limited to basic field breakdowns | **Best** — full Elasticsearch Query DSL, multi-level aggregations, index deletion (`DELETE /pre-ticket-*`), and cluster diagnostics |
| **Sharing reproducible API queries** | UI-only | **Best** — copy-pasteable REST queries (`GET`, `POST`, `DELETE`) that work identically via `curl` |
