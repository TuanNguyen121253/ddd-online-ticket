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
}
