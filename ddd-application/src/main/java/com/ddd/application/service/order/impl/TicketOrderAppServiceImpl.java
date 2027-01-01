package com.ddd.application.service.order.impl;

import com.ddd.application.service.order.CacheExecutionMode;
import com.ddd.application.service.order.StockDeductionMode;
import com.ddd.application.service.order.TicketOrderAppService;
import com.ddd.application.service.order.cache.StockOrderCacheService;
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
    @Autowired
    private StockOrderCacheService stockOrderCacheService;

    @Override
    public boolean decreaseStockLevel1(Long ticketId, int quantity) {
        return getStockAvailableAndDeductAtDb(ticketId, quantity, StockDeductionMode.NON_IDEMPOTENT_DECREMENT);
    }

    @Override
    public boolean decreaseStockLevel3CAS(Long ticketId, int quantity) {
        return getStockAvailableAndDeductAtDb(ticketId, quantity, StockDeductionMode.COMPARE_AND_SWAP);
    }

    @Override
    public boolean decreaseStockAtDbNonIdempotence(Long ticketId, int quantity) {
        return getStockAvailableAndDeductAtDb(ticketId, quantity, StockDeductionMode.NON_IDEMPOTENT_DECREMENT);
    }

    @Override
    public boolean decreaseStockAtDbCAS(Long ticketId, int quantity) {
        return getStockAvailableAndDeductAtDb(ticketId, quantity, StockDeductionMode.COMPARE_AND_SWAP);
    }

    private boolean getStockAvailableAndDeductAtDb(Long ticketId, int quantity, StockDeductionMode stockDeductionMode) {
        try {
            // A concurrent write can make this read stale. The UPDATE checks stock again.
            int stockAvailable = ticketOrderDomainService.getStockAvailable(ticketId);
            if (stockAvailable < quantity) {
                log.info("Case: stockAvailable < quantity | {}, {}", stockAvailable, quantity);
                return false;
            }
            if (stockDeductionMode.equals(StockDeductionMode.COMPARE_AND_SWAP)) {
                return ticketOrderDomainService.decreaseStockLevel3CAS(ticketId, stockAvailable, quantity);
            } else if (stockDeductionMode.equals(StockDeductionMode.NON_IDEMPOTENT_DECREMENT)) {
                // A concurrent write can make this read stale. The UPDATE checks stock again.
                return ticketOrderDomainService.decreaseStockLevel1(ticketId, quantity);
            } else {
                return false;
            }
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
    public boolean decreaseStockWithCacheNonIdempotence(Long ticketId, int quantity) {
        return checkCacheAndDeduct(ticketId, quantity, CacheExecutionMode.STANDARD);
    }

    @Override
    public boolean decreaseStockWithLuaNonIdempotence(Long ticketId, int quantity) {
        return checkCacheAndDeduct(ticketId, quantity, CacheExecutionMode.LUA_SCRIPT);
    }

    private boolean checkCacheAndDeduct(Long ticketId, int quantity, CacheExecutionMode cacheExecutionMode) {
        try {
            int cacheDeductionResult = 0;
            if (cacheExecutionMode.equals(CacheExecutionMode.STANDARD)) {
                cacheDeductionResult = stockOrderCacheService.decreaseStockCache(ticketId, quantity);
            } else if (cacheExecutionMode.equals(CacheExecutionMode.LUA_SCRIPT)) {
                cacheDeductionResult = stockOrderCacheService.decreaseStockCacheByLUA(ticketId, quantity);
            }
            if (cacheDeductionResult == 0) {
                log.debug("Stock cache rejected deduction ticketId={} quantity={} mode={}", ticketId, quantity, cacheExecutionMode);
                return false;
            }
            boolean databaseDeducted = ticketOrderDomainService.decreaseStockLevel1(ticketId, quantity);
            if (!databaseDeducted) {
                log.warn("Stock deducted in Redis but MySQL updated no rows ticketId={} quantity={} mode={}",
                        ticketId, quantity, cacheExecutionMode);
            }
            return databaseDeducted;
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
