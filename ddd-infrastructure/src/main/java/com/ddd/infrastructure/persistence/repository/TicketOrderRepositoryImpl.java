package com.ddd.infrastructure.persistence.repository;

import com.ddd.domain.repository.TicketOrderRepository;
import com.ddd.infrastructure.persistence.mapper.TicketOrderJPAMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class TicketOrderRepositoryImpl implements TicketOrderRepository {
    @Autowired
    private TicketOrderJPAMapper ticketOrderJPAMapper;

    @Override
    public boolean decreaseStockLevel1(Long tickerId, int quantity) {
//        log.info("Run test:decreaseStockLevel1 with: | {}, {} ", tickerId, quantity);
        return ticketOrderJPAMapper.decreaseStockLevel1(tickerId, quantity) > 0;
    }

    @Override
    public boolean decreaseStockLevel3CAS(Long tickerId, int oldStockAvailable, int orderQuantity) {
        log.info("Run test:decreaseStockLevel3CAS with: | {}, {}, {} ", tickerId, oldStockAvailable, orderQuantity);
        return ticketOrderJPAMapper.decreaseStockLevel3CAS(tickerId, oldStockAvailable, orderQuantity) > 0;
    }

    @Override
    public int getStockAvailable(Long ticketId) {
        return ticketOrderJPAMapper.getStockAvailable(ticketId);
    }
}
