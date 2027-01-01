package com.ddd.application.service.order.cache;

import com.ddd.application.model.cache.TicketDetailCache;
import com.ddd.application.service.cache.TicketDetailCacheServiceRefactor;
import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class StockOrderCacheService {
    // Redis returns the applied flag and both stock values from the same execution.
    private static final DefaultRedisScript<List> DECREASE_STOCK_SCRIPT = new DefaultRedisScript<>("""
            local value = redis.call('GET', KEYS[1])
            if not value then
                return redis.error_reply('Stock key is missing: ' .. KEYS[1])
            end
            local stock = tonumber(value)
            if not stock then
                return redis.error_reply('Stock key is not numeric: ' .. KEYS[1])
            end
            local quantity = tonumber(ARGV[1])
            if stock < quantity then
                return {0, stock, stock}
            end
            local remaining = stock - quantity
            redis.call('SET', KEYS[1], remaining)
            return {1, stock, remaining}
            """, List.class);

    @Autowired
    private TicketDetailCacheServiceRefactor ticketDetailCacheServiceRefactor;
    @Autowired
    private RedisInfrasService redisInfrasService;

    public boolean addStockAvailableToCache(Long ticketId) {
        // validate ticketId
        if (ticketId == null) {
            return false;
        }

        // get TicketDetailCache
        TicketDetailCache ticketDetailCache = ticketDetailCacheServiceRefactor.getTicketDetailById(ticketId, null);
        if (ticketDetailCache == null) {
            return false;
        }

        String keyItemStockCache = getKeyItemStockCache(ticketId);
        int stock = ticketDetailCache.getTicketDetail().getStockAvailable();
        redisInfrasService.setInt(keyItemStockCache, stock);
        log.info("Stock cache warmed from ticket detail ticketId={} key={} redisStock={}",
                ticketId, keyItemStockCache, stock);
        return true;
    }

    public int decreaseStockCache(Long ticketId, int quantity) {
        // 1. get stockAvailable
        String keyItemStockCache = getKeyItemStockCache(ticketId);
        int stockAvailable = redisInfrasService.getInt(keyItemStockCache);
        log.info("stockAvailable: {}, {}, {} ", keyItemStockCache, stockAvailable, stockAvailable - quantity);
        if (stockAvailable >= quantity) {
            log.info("Warning stock cache racing happens {}", stockAvailable - quantity);
            redisInfrasService.setInt(keyItemStockCache, stockAvailable - quantity);
            return 1;
        }
        // else stockAvailable < quantity, return
        return 0;
    }

//    // original method
//    public int decreaseStockCacheByLUA(Long ticketId, Integer quantity) {
//        // 1. Get Stock Available
//        String keyStockLUA = getKeyItemStockCache(ticketId);
//        String luaScript = "local stock = tonumber(redis.call('GET', KEYS[1])); " +
//                "if (stock >= tonumber(ARGV[1])) then " +
//                "   redis.call('SET', KEYS[1], stock - tonumber(ARGV[1])); " +
//                "   return 1; " +
//                "end; " +
//                "   return 0; ";
//        // Execute Lua script
//        DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>(luaScript, Long.class);
//        Long result = redisInfrasService.getRedisTemplate().execute(redisScript, Collections.singletonList(keyStockLUA), quantity);
////        log.info("Lua result: {}", result.intValue());
//        return result.intValue(); // Shouldn't
//    }

    public int decreaseStockCacheByLUA(Long ticketId, Integer quantity) {
        String key = getKeyItemStockCache(ticketId);
        List<?> result = Objects.requireNonNull(
                redisInfrasService.getRedisTemplate().execute(DECREASE_STOCK_SCRIPT, List.of(key), quantity),
                "Redis returned no result for the stock deduction script");
        int applied = ((Number) result.get(0)).intValue();
        long stockBefore = ((Number) result.get(1)).longValue();
        long stockAfter = ((Number) result.get(2)).longValue();
        log.info("Lua stock deduction ticketId={} key={} quantity={} applied={} redisStockBefore={} redisStockAfter={}",
                ticketId, key, quantity, applied == 1, stockBefore, stockAfter);
        if (applied == 1 && stockAfter == 0) {
            log.info("Lua stock exhausted ticketId={} key={} quantity={} redisStockBefore={} redisStockAfter={}",
                    ticketId, key, quantity, stockBefore, stockAfter);
        }
        return applied;
    }

    private String getKeyItemStockCache(Long ticketId) {
        return "TICKET:" + ticketId + ":STOCK";
    }
}
