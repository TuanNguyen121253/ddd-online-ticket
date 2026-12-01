package com.ddd.application.service.event.implimentation;

import com.ddd.application.service.event.EventAppService;
import org.springframework.stereotype.Service;

@Service
public class EventAppServiceImpl implements EventAppService {
    @Override
    public String sayHi() {
        return "Welcome to Application > Service > Event > Implementation";
    }
}
