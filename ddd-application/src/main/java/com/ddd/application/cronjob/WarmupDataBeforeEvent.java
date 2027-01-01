package com.ddd.application.cronjob;

import com.ddd.application.service.order.cache.StockOrderCacheService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class WarmupDataBeforeEvent {

    @Autowired
    private StockOrderCacheService stockOrderCacheService;
//    @Scheduled(cron = "*/10 * * * * ?")
//    public void loadDataTicketItemEveryTenSecond() {
//        log.info("Load ticket item... warmup..| {}", System.currentTimeMillis());
//    }

    @PostConstruct
    public void loadDataTicketItemOnce() {
        Long ticketId3 = 3L;
        log.info("Warm up ticketId={} stock in cache", ticketId3);
        stockOrderCacheService.addStockAvailableToCache(ticketId3);
        Long ticketId4 = 4L;
        log.info("Warm up ticketId={} stock in cache", ticketId4);
        stockOrderCacheService.addStockAvailableToCache(ticketId4);
    }
}
