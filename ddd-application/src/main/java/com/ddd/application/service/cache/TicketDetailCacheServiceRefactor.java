package com.ddd.application.service.cache;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.ddd.domain.model.entity.TicketDetail;
import com.ddd.domain.service.TicketDetailDomainService;
import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedLocker;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class TicketDetailCacheServiceRefactor {

    @Autowired
    private RedisDistributedService redisDistributedService;
    @Autowired // Khai bao cache
    private RedisInfrasService redisInfrasService;
    @Autowired
    private TicketDetailDomainService ticketDetailDomainService;

    // private static final Logger log = LoggerFactory.getLogger(TicketDetailCacheService.class);
    // use guava
    private final static Cache<Long, TicketDetail> ticketDetailLocalCache = CacheBuilder.newBuilder()
            .initialCapacity(10)
            .concurrencyLevel(12)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .build();

    public boolean orderTicketByUser(Long ticketId){
        ticketDetailLocalCache.invalidate(ticketId); // remove local cache
        redisInfrasService.delete(genEventItemKey(ticketId));
        return true;
    }
    /**
     * get ticket item by id in cache
     */
    public TicketDetail getTicketDetailById(Long ticketId) {
        // 1 - get data from local cache
        TicketDetail TicketDetail = getTicketDetailLocalCache(ticketId);

        if (TicketDetail != null) {
            log.info("01: GET TICKET FROM LOCAL CACHE");
            return TicketDetail;
        }
        return getTicketDetailDistributedCache(ticketId);
    }

    /**
     * get ticket from distributed cache
     */
    public TicketDetail getTicketDetailDistributedCache(Long ticketId) {
        // 1 - get data
        TicketDetail ticketDetail = redisInfrasService.getObject(genEventItemKey(ticketId), TicketDetail.class);
        if(ticketDetail == null){
            ticketDetail = getTicketDetailDatabase(ticketId);
        } else {
            log.info("02: GET TICKET FROM DISTRIBUTED CACHE NO LOCK");
        }
        // 2 - put data to local cache
        ticketDetailLocalCache.put(ticketId, ticketDetail); //.. consistency cache
        return ticketDetail;
    }

    /**
     * get ticket from database
     */
    public TicketDetail getTicketDetailDatabase(Long ticketId) {
        RedisDistributedLocker locker = redisDistributedService.getDistributedLock(genEventItemKeyLock(ticketId));
        try {
            // 1 - Tao lock
            boolean isLock = locker.tryLock(1, 5, TimeUnit.SECONDS);
            // Lưu ý: Cho dù thành công hay không cũng phải unLock, bằng mọi giá.
            if (!isLock) {
                return null; // return retry
            }
            // Get cache
            TicketDetail TicketDetail = redisInfrasService.getObject(genEventItemKey(ticketId), TicketDetail.class);
            // 2. YES
            if (TicketDetail != null) {
                log.info("02: GET TICKET FROM DISTRIBUTED CACHE AFTER LOCK");
                return TicketDetail;
            }
            log.info("03: GET TICKET FROM DATABASE");
            TicketDetail ticketDetail = ticketDetailDomainService.getTicketDetailById(ticketId);
            // set data to distributed cache
            redisInfrasService.setObject(genEventItemKey(ticketId), ticketDetail);
            return ticketDetail;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }finally {
            locker.unlock();
        }
    }

    /**
     * get ticket from local cache
     */
    public TicketDetail getTicketDetailLocalCache(Long ticketId) {
        // get cache from GUAVA
        return ticketDetailLocalCache.getIfPresent(ticketId);
    }

    private String genEventItemKey(Long ticketId) {
        return "PRO_TICKET:ITEM:" + ticketId;
    }

    private String genEventItemKeyLock(Long ticketId) {
        return "PRO_LOCK_KEY_ITEM" + ticketId;
    }
}
