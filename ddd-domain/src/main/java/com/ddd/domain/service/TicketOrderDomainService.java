package com.ddd.domain.service;

public interface TicketOrderDomainService {
    boolean decreaseStockLevel1(Long ticketId, int quantity);
    boolean decreaseStockLevel3CAS(Long ticketId, int oldStockAvailable, int orderQuantity);

    // get stockAvailable
    int getStockAvailable(Long ticketId);
}
