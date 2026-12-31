package com.ddd.application.service.order;

public interface TicketOrderAppService {
    boolean decreaseStockLevel1(Long ticketId, int quantity);
    boolean decreaseStockLevel3CAS(Long ticketId, int quantity);
    boolean decreaseStockAtDbNonIdempotence(Long ticketId, int quantity);
    boolean decreaseStockAtDbCAS(Long ticketId, int quantity);
    boolean decreaseStockWithCacheNonIdempotence(Long ticketId, int quantity);

    boolean decreaseStockWithLuaNonIdempotence(Long ticketId, int quantity);

    int getStockAvailable(Long ticketId);
}
