package com.ddd.controller.resource;

import com.ddd.application.service.event.EventAppService;
import com.ddd.domain.service.HiDomainService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.security.SecureRandom;

@RestController
@RequestMapping()
public class WelcomeController {
    @Autowired
    private EventAppService eventAppService;

    /* Code block to illustrate resilience4j ratelimiter */
    @GetMapping("/hi")
    @RateLimiter(name="backendA", fallbackMethod = "fallbackHello")
    public String sayHi() {
        return eventAppService.sayHi();
    }

    @GetMapping("/hi/v1")
    @RateLimiter(name="backendB", fallbackMethod = "fallbackHello")
    public String sayHiV1() {
        return eventAppService.sayHi();
    }

    public String fallbackHello(Throwable throwable) {
        return "429 Too many requests\n";
    }
    /* Code block to illustrate resilience4j ratelimiter - END */

    /* Code block to illustrate resilience4j circuit breaker */
    @Autowired
    private RestTemplate restTemplate;

    private static final SecureRandom securerandom = new SecureRandom();
    @GetMapping("/run-circuit-breaker")
    @CircuitBreaker(name="checkRandom", fallbackMethod = "fallbackCircuitBreaker")
    public String runNoCircuitBreaker() {
        int randId = securerandom.nextInt(20) + 1;
        final String url = "https://fakestoreapi.com/products/" + randId;
        return restTemplate.getForObject(url, String.class);
    }

    public String fallbackCircuitBreaker(Throwable throwable) {
        return "fakestoreapi not available!";
    }
    /* Code block to illustrate resilience4j circuit breaker END */

    @GetMapping
    public String homeWelcome() {
        return "Welcome to online ticket website using DDD architecture in Java";
    }

    @GetMapping("/controller")
    public String controllerWelcome() {
        return "Welcome to Controller Layer";
    }

    @GetMapping("/application")
    public String callWelcomeFromApplication() {
        return eventAppService.sayHi();
    }

    @Autowired
    private HiDomainService hiDomainService;
    @GetMapping("/domain")
    public String callWelcomeFromDomain() {
        return hiDomainService.sayHi();
    }
}
