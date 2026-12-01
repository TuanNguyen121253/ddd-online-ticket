package com.ddd.controller.resource;

import com.ddd.application.service.event.EventAppService;
import com.ddd.domain.service.HiDomainService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping()
public class WelcomeController {
    @Autowired
    private EventAppService eventAppService;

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
        return "Too many requests\n";
    }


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
