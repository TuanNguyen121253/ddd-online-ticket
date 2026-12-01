# Online Ticket System (DDD Architecture)

A high-concurrency online ticket booking backend built with **Java 23**, **Spring Boot 3.4.5**, and **Domain-Driven Design (DDD)**.

---

## Non-Functional Requirements
This project is engineered around three core system design pillars:
1. **High Traffic:** Protects entry points against flash-sale traffic spikes using Resilience4j rate limiting and circuit breaking.
2. **High Concurrency:** Prevents overselling and race conditions during concurrent ticket reservations.
3. **High Performance:** Minimizes latency across domain operations and data access layers.

---

## Multi-Module DDD Architecture

```text
ddd-online-ticket/
├── ddd-start/           # Application entry point (StartApplication.java) & global configuration (application.yml)
├── ddd-controller/      # Interfaces layer: REST APIs, request/response DTOs, and traffic protection annotations
├── ddd-application/     # Application layer: Use cases, command/query orchestration, and transaction boundaries
├── ddd-domain/          # Domain layer (Core): Entities, Value Objects, Aggregates, Domain Services, and Repository interfaces
├── ddd-infrastructure/  # Infrastructure layer: Database persistence, Redis caching, messaging, and external adapters
├── docs/                # Architecture notes, benchmarks, and learning screenshots
└── pom.xml              # Parent Maven BOM & dependency management
```

### Module Dependency Flow
```text
ddd-start
  ├──▶ ddd-controller ──▶ ddd-application ──▶ ddd-domain ◀── ddd-infrastructure
  └──▶ ddd-infrastructure
```
> **Rule:** `ddd-domain` has zero dependencies on outer layers or frameworks—all technical implementations depend inward on the domain.

---

## Tech Stack
* **Language:** Java 23 (compiled on Temurin JDK 25 via SDKMAN!)
* **Framework:** Spring Boot 3.4.5, Spring AOP
* **Fault Tolerance:** Resilience4j (`RateLimiter`, `CircuitBreaker`)
* **Build Tool:** Apache Maven (Multi-Module)

---

## Getting Started

### Prerequisites
* Java 23+ (managed via [SDKMAN!](https://sdkman.io))
* Maven 3.9+

### Build & Run
```bash
# Clean and compile all modules
mvn clean compile

# Run the application (starts on port 1122)
mvn -pl ddd-start spring-boot:run
```

---

## Learning Notes & Architecture Docs
* [High Traffic Protection: Resilience4j RateLimiter](./docs/01-high-traffic-resilience4j.md)
