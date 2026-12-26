package com.ddd;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Bootstrap entry point for the ddd-online-ticket application.
 *
 * <p>Architectural Role:
 * - Lives in the outermost {@code ddd-start} module, which pulls in {@code ddd-controller},
 *   {@code ddd-application}, {@code ddd-infrastructure}, and {@code ddd-domain} transitively.
 * - Launched via IntelliJ IDEA Run Configuration ("Java DDD Online Ticket") with working directory
 *   set to the repository root so relative log files (e.g., {@code app.log}) are written there.
 */
// Enables Spring's background task scheduler so RuntimePoolMonitor can poll live pool metrics
// every few seconds during high-RPS Vegeta load tests.
@EnableScheduling
// Scans all packages under "com.ddd" across all 5 DDD modules for @Component, @Service, @Repository, and @RestController.
@SpringBootApplication(scanBasePackages = "com.ddd")
// Explicitly registers Spring Data JPA repositories (e.g., TicketDetailJPAMapper in ddd-infrastructure).
@EnableJpaRepositories(basePackages = "com.ddd")
// Explicitly scans JPA @Entity classes across all modules for Hibernate ORM mapping.
@EntityScan(basePackages = "com.ddd")
public class StartApplication {

    public static void main(String[] args) {
        // Bootstraps the Spring ApplicationContext, embedded Tomcat server (port 1122),
        // HikariCP MySQL pool, Lettuce Redis pool, and Redisson distributed lock client.
        SpringApplication.run(StartApplication.class, args);
    }
}
