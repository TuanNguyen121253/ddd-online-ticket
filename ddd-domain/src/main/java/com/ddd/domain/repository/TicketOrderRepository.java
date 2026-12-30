package com.ddd.domain.repository;

public interface TicketOrderRepository {
    boolean decreaseStockLevel1(Long tickerId, int quantity);

    int getStockAvailable(Long ticketId);
}
