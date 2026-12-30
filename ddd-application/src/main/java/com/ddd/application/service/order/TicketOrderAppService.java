package com.ddd.application.service.order;

public interface TicketOrderAppService {
    boolean decreaseStockLevel1(Long ticketId, int quantity);

    int getStockAvailable(Long ticketId);
}
