package com.ddd.application.service.cache;

import com.ddd.domain.model.entity.TicketDetail;
import com.ddd.domain.service.TicketDetailDomainService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TicketDetailCacheService {
    @Autowired
    private TicketDetailDomainService ticketDetailDomainService;

    public TicketDetail getTicketDetail(Long id) {
        return ticketDetailDomainService.getTicketDetailById(id);
    }
}
