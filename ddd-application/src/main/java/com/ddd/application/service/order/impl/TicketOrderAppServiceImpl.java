package com.ddd.application.service.order.impl;

import com.ddd.application.service.order.TicketOrderAppService;
import com.ddd.domain.service.TicketOrderDomainService;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class TicketOrderAppServiceImpl implements TicketOrderAppService {
    @Autowired
    private TicketOrderDomainService ticketOrderDomainService;

    @Override
    public boolean decreaseStockLevel1(Long ticketId, int quantity) {
        try {

            // A concurrent write can make this read stale. The UPDATE checks stock again.
            int stockAvailable = ticketOrderDomainService.getStockAvailable(ticketId);
            if (stockAvailable < quantity) {
                log.info("Case: stockAvailable < quantity | {}, {}", stockAvailable, quantity);
                return false;
            }
            // This write does not invalidate cached ticket details.
            return ticketOrderDomainService.decreaseStockLevel1(ticketId, quantity);
        } catch (PessimisticLockException e) {
            // The boolean result does not distinguish lock failure from low stock.
            log.warn("Pessimistic Locking failed for ticketId={}", ticketId);
            return false;
        } catch (LockTimeoutException e) {
            log.error("Lock timeout while processing ticketId={}", ticketId, e);
            return false;
        } catch (Exception e) {
            log.error("Unexpected error when decreasing stock for ticketId={}", ticketId, e);
            return false;
        }
    }

    @Override
    public int getStockAvailable(Long ticketId) {
        return ticketOrderDomainService.getStockAvailable(ticketId);
    }
}
