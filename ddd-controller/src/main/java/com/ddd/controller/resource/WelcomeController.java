package com.ddd.controller.resource;

import com.ddd.application.service.event.EventAppService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping()
public class WelcomeController {
    @Autowired
    private EventAppService eventAppService;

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
}
