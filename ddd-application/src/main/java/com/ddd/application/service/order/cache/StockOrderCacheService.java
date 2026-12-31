package com.ddd.application.service.order.cache;

import com.ddd.application.model.cache.TicketDetailCache;
import com.ddd.application.service.cache.TicketDetailCacheServiceRefactor;
import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
@Slf4j
public class StockOrderCacheService {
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
        log.info("getKeyItemStockCache() | {}, {}, {}", ticketId, keyItemStockCache,
                ticketDetailCache.getTicketDetail().getStockAvailable());
        // set ticket stock in cache
        redisInfrasService.setInt(keyItemStockCache, ticketDetailCache.getTicketDetail().getStockAvailable());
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

    public int decreaseStockCacheByLUA(Long ticketId, Integer quantity) {
        // 1. Get Stock Available
        String keyStockLUA = getKeyItemStockCache(ticketId);
        String luaScript = "local stock = tonumber(redis.call('GET', KEYS[1])); " +
                "if (stock >= tonumber(ARGV[1])) then " +
                "   redis.call('SET', KEYS[1], stock - tonumber(ARGV[1])); " +
                "   return 1; " +
                "end; " +
                "   return 0; ";
        // Execute Lua script
        DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>(luaScript, Long.class);
        Long result = redisInfrasService.getRedisTemplate().execute(redisScript, Collections.singletonList(keyStockLUA), quantity);
//        log.info("Lua result: {}", result.intValue());
        return result.intValue(); // Shouldn't
    }

    private String getKeyItemStockCache(Long ticketId) {
        return "TICKET:" + ticketId + ":STOCK";
    }
}
