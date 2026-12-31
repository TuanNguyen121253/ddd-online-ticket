package com.ddd.domain.service.impl;

import com.ddd.domain.repository.TicketOrderRepository;
import com.ddd.domain.service.TicketOrderDomainService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TicketOrderDomainServiceImpl implements TicketOrderDomainService {
    @Autowired
    private TicketOrderRepository ticketOrderRepository;

    @Override
    public boolean decreaseStockLevel1(Long ticketId, int quantity) {
        return ticketOrderRepository.decreaseStockLevel1(ticketId, quantity);
    }

    @Override
    public boolean decreaseStockLevel3CAS(Long ticketId, int oldStockAvailable, int orderQuantity) {
        return ticketOrderRepository.decreaseStockLevel3CAS(ticketId, oldStockAvailable, orderQuantity);
    }

    @Override
    public int getStockAvailable(Long ticketId) {
        return ticketOrderRepository.getStockAvailable(ticketId);
    }
}
