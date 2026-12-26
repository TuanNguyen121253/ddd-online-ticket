# The domain dependency problem

**Status:** open. The fix in section 5 is a proposal; no source code has been changed for it.

## 1. Summary

`ddd-domain` should contain only business code. Today it depends on JPA, Hibernate, Spring and an embedded web server. The module arrows are correct (nothing inside the project is imported by the domain), but the **libraries** are not.

Recommendation: move the libraries to the modules that use them, then separate the domain ticket from the database ticket. Do this before the booking work, while the domain has one entity.

## 2. What is wrong

| # | Problem | Evidence |
| --- | --- | --- |
| 1 | The domain declares the full JPA starter | `ddd-domain/pom.xml`: `spring-boot-starter-data-jpa` |
| 2 | The domain inherits web, AOP, Actuator and Resilience4j | Root `pom.xml`: listed under `<dependencies>`, which every module inherits |
| 3 | The entity describes a database table | `TicketDetail.java`: `@Entity`, `@Table(name = "ticket_item")`, `@Id`, `@GeneratedValue` |
| 4 | The domain service is a Spring class | `TicketDetailDomainServiceImpl.java`: `@Service`, `@Autowired` |

Measured with `mvn dependency:tree` and `dependency:list` on 2026-12-26: `ddd-domain` resolves **87** compile and runtime libraries, including `hibernate-core`, `HikariCP`, `spring-web` and `tomcat-embed-core`.

The comment in `ddd-domain/pom.xml` says the dependency gives JPA annotations "without pulling in heavy Hibernate or Spring Data". That is incorrect. The annotations alone are in `jakarta.persistence:jakarta.persistence-api`; the starter brings everything.

## 3. Why it happened

- **Convenience.** One class for both the table and the business object means less code. That is reasonable for a small read-only feature.
- **Starter instead of API.** The starter was chosen where only annotations were needed.
- **`<dependencies>` and `<dependencyManagement>` were mixed up.** `dependencyManagement` only fixes versions. `dependencies` in a parent POM adds the library to every child.

## 4. Why it matters

| Effect | Example in this project |
| --- | --- |
| **Nothing stops a mistake.** | A developer could import `RestController` or `EntityManager` in the domain, and it would compile |
| **The table shapes the business object.** | Renaming a column means editing the domain |
| **Rules are hard to protect.** | JPA needs a no-argument constructor, and `@Data` adds public setters, so any code can call `setStockAvailable(-5)` |
| **One change reaches three places.** | `TicketDetail` is the table mapping, the business object and the Redis JSON |

What it does **not** cause: no runtime bug or measured slowdown comes from this. It is a maintenance cost, and it grows when booking rules arrive.

## 5. How to fix it

### Options

| Option | Domain depends on | Work | Trade-off |
| --- | --- | --- | --- |
| A. Do nothing | JPA, Spring, web | None | Cost grows with each entity |
| B. Clean the POMs only | JPA annotations, `spring-context` | Small | The compiler blocks web and Hibernate code, but the table still shapes the entity |
| **C. Separate the models (recommended)** | Lombok only, at compile time | Medium | One more class and a mapping per entity |

B is the first half of C, so it is never wasted.

### Step 1: move libraries to where they are used

Remove everything except Lombok from the root `<dependencies>`, then declare:

| Module | Add | Because |
| --- | --- | --- |
| `ddd-domain` | nothing (remove the JPA starter) | |
| `ddd-infrastructure` | `spring-boot-starter-data-jpa`, `spring-boot-starter-json` | JPA repository; Redis JSON |
| `ddd-application` | `micrometer-core` | `TicketCacheMetrics` |
| `ddd-controller` | `spring-boot-starter-web` | REST controllers |
| `ddd-start` | `spring-boot-starter-actuator`, `spring-boot-starter-aop`, `resilience4j-spring-boot3` | Monitoring; `RuntimePoolMonitor` |

Steps 1 to 3 belong together: the domain does not compile after step 1 alone. For option B, give the domain `jakarta.persistence-api` and `spring-context`, and stop here.

### Step 2: separate the two tickets

- `ddd-domain`: `TicketDetail` without JPA annotations.
- `ddd-infrastructure`: new `persistence/entity/TicketDetailEntity` with the annotations.
- `TicketDetailJPAMapper` uses `TicketDetailEntity`, including in its JPQL query.
- `TicketDetailRepositoryImpl` converts:

```java
public Optional<TicketDetail> findById(Long id) {
    return ticketDetailJPAMapper.findById(id).map(TicketDetailRepositoryImpl::toDomain);
}
```

The `TicketDetailRepository` interface does not change, so the application and controller layers do not either.

### Step 3: remove Spring from the domain service

Use a constructor in `TicketDetailDomainServiceImpl`, and create the bean in `ddd-start`:

```java
@Configuration
public class DomainConfig {
    @Bean
    TicketDetailDomainService ticketDetailDomainService(TicketDetailRepository repository) {
        return new TicketDetailDomainServiceImpl(repository);
    }
}
```

Keeping only `@Service` in the domain is a common compromise. It costs one small dependency, `spring-context`. Record it as a decision if you choose it.

### Step 4: use the freedom

Give `TicketDetail` behaviour instead of setters, for example `isOnSale(now)` and `reserve(quantity)`. Without this step the domain is clean but still empty.

The cached JSON is built from `TicketDetail`. If its fields change here, delete the `PRO_TICKET:ITEM:*` keys when deploying, because they have no expiry.

## 6. Has this been tried?

Yes, steps 1 to 3 were applied to a temporary copy on 2026-12-26 and then discarded:

- All modules compiled, and `ddd-domain` depended on Lombok only.
- The application started, and all three ticket endpoints returned ticket 1 with HTTP 200.
- Not tested: load, a cache miss under the lock, or step 4. The project has no automated tests.

## 7. Keeping it fixed

After the change, `mvn dependency:tree -pl ddd-domain` should list only Lombok. An ArchUnit test or a Maven Enforcer rule can check this in every build; neither exists today.

If you accept option C, record the decision in `docs/03-system-decisions/`.
