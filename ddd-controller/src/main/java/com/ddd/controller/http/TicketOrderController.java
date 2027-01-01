package com.ddd.controller.http;

import com.ddd.application.service.order.TicketOrderAppService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
@Slf4j
public class TicketOrderController {
    @Autowired
    private TicketOrderAppService ticketOrderAppService;
    // This GET changes stock. A retry after a lost response can deduct again.
    // The path binds any int, including negative quantities that increase stock.
    @GetMapping("/{ticketId}/{quantity}/level1")
    public boolean orderTicketLevel1(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
        log.info("Controller:->orderTicketLevel1 | {}, {}", ticketId, quantity);
        return ticketOrderAppService.decreaseStockLevel1(ticketId, quantity);
    }

    /** Use cache, stock deduction method is compare and swap - CAS
     */
    @GetMapping("/{ticketId}/{quantity}/cas")
    public boolean orderTicketByLevel3(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
        log.info("Controller:->orderTicketByLevel3 | {}, {}", ticketId, quantity);
        return ticketOrderAppService.decreaseStockLevel3CAS(ticketId, quantity);
    }

    /** stock deduction directly at database, deduction method is relative decrement, non-idempotence */
    @GetMapping("/learning/{ticketId}/{quantity}/database-non-idempotence")
    public boolean orderTicketDeductionNonIdempotenceAtDB(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
        return ticketOrderAppService.decreaseStockAtDbNonIdempotence(ticketId, quantity);
    }

    /** stock deduction directly at database, deduction method is compare and swap - CAS */
    @GetMapping("/learning/{ticketId}/{quantity}/database-compareandswap")
    public boolean orderTicketDeductionCASAtDB(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
//        log.info("Run test:orderTicketDeductionCASAtDB with: | {}, {} ", ticketId, quantity);
        return ticketOrderAppService.decreaseStockAtDbCAS(ticketId, quantity);
    }

    /** stock deduction with cache before database, deduction method is relative decrement, non-idempotence */
    @GetMapping("/learning/{ticketId}/{quantity}/cache-non-idempotence")
    public boolean orderTicketDeductionNonIdempotenceWithCache(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
        return ticketOrderAppService.decreaseStockWithCacheNonIdempotence(ticketId, quantity);
    }

    /** stock deduction with lua script before database, deduction method is relative decrement, non-idempotence */
    @GetMapping("/learning/{ticketId}/{quantity}/lua-non-idempotence")
    public boolean orderTicketDeductionNonIdempotenceWithLua(
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("quantity") int quantity
    ) {
        return ticketOrderAppService.decreaseStockWithLuaNonIdempotence(ticketId, quantity);
    }
//    /** stock deduction with cache before database, deduction method is compare and swap - CAS */
//    @GetMapping("/{ticketId}/{quantity}/cache-compareandswap")
//    public boolean orderTicketDeductionCASWithCache(
//            @PathVariable("ticketId") Long ticketId,
//            @PathVariable("quantity") int quantity
//    ) {
//        return ticketOrderAppService.decreaseStockWithCacheCAS(ticketId, quantity);
//    }
}
