package com.ddd.domain.repository;

public interface TicketOrderRepository {
    boolean decreaseStockLevel1(Long tickerId, int quantity);
    boolean decreaseStockLevel3CAS(Long tickerId, int oldStockAvailable, int orderQuantity);

    int getStockAvailable(Long ticketId);
}
