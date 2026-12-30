package com.ddd.domain.service;

public interface TicketOrderDomainService {
    boolean decreaseStockLevel1(Long ticketId, int quantity);

    // get stockAvailable
    int getStockAvailable(Long ticketId);
}
