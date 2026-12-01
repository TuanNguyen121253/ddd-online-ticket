package com.ddd.application.service.event.implimentation;

import com.ddd.application.service.event.EventAppService;
import com.ddd.domain.service.HiDomainService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class EventAppServiceImpl implements EventAppService {

    // Call Domain Service class
    @Resource
    private HiDomainService hiDomainService;
    @Override
    public String sayHi() {
        return hiDomainService.sayHi();
    }
}
