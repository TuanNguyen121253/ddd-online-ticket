package com.ddd.application.service.cache;

import com.ddd.application.exception.TicketBusyException;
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
public class TicketDetailCacheService {
    @Autowired
    private RedisDistributedService redisDistributedService;
    @Autowired // Khai bao cache
    private RedisInfrasService redisInfrasService;
    @Autowired
    private TicketDetailDomainService ticketDetailDomainService;
    @Autowired
    private TicketCacheMetrics metrics;

    public TicketDetail getTicketDetail(Long id) {
        return ticketDetailDomainService.getTicketDetailById(id);
    }

    // Methods to paste into your ticket cache service. This is not a complete class.
    //
    // Also needed in that class:
    //   - a TicketCacheMetrics field named "metrics", injected like your other fields
    //   - imports: java.util.concurrent.TimeUnit, org.springframework.http.HttpStatus,
    //              org.springframework.web.server.ResponseStatusException
    // Keep your genEventItemKey, getTicketDetailFromRedis and getTicketDetailFromDb methods.

    /**
     * Plain cache-aside (lazy loading), used by /l2-cache.
     *
     * 1. Read Redis. On a hit, return at once.
     * 2. On a miss, read the database, store the result in Redis and return it.
     *
     * Known limit (cache stampede): if a popular key is missing, many requests miss at the
     * same moment and all of them read the database.
     */
    public TicketDetail getTicketDetailL2Cache(Long ticketId) {
        TicketDetail cached = readCache(TicketCacheMetrics.L2, ticketId);
        if (cached != null) {
            metrics.hit(TicketCacheMetrics.L2);
            return cached;
        }
        metrics.miss(TicketCacheMetrics.L2);
        return loadAndCache(TicketCacheMetrics.L2, ticketId);
    }

    /**
     * Cache-aside protected by a Redisson distributed lock, used by /distributed-lock-l2-cache.
     *
     * Goal: when a key is missing, only ONE request (across all application instances)
     * reads the database. The others wait, then read what it stored in Redis.
     *
     * A cache hit never touches the lock, so with a warm cache this costs the same as
     * plain cache-aside.
     */
    public TicketDetail getTicketDetailByIdL2CacheWithDistributedLock(Long id) {
        String flow = TicketCacheMetrics.LOCK;

        // Step 1: fast path without a lock
        TicketDetail cached = readCache(flow, id);
        if (cached != null) {
            metrics.hit(flow);
            return cached;
        }
        metrics.miss(flow);

        // Step 2: one lock per ticket, so different tickets do not block each other
        RedisDistributedLocker locker = redisDistributedService.getDistributedLock("PRO_LOCK_KEY_ITEM" + id);

        // Remembers whether THIS request owns the lock; used in finally
        boolean locked = false;
        try {
            long start = System.nanoTime();
            try {
                // Wait at most 1 s for the lock. Once acquired, it expires after 5 s,
                // so a crashed instance cannot hold it forever.
                // Note: a database load longer than 5 s would lose the lock before it finishes.
                locked = locker.tryLock(1, 5, TimeUnit.SECONDS);
            } finally {
                metrics.lockWait(System.nanoTime() - start);
            }

            if (!locked) {
                metrics.lockTimeout();
                // The lock owner may have filled the cache while we were waiting
                cached = readCache(flow, id);
                if (cached != null) {
                    return cached;
                }
                // FIX: the old code returned null here, so the client got "success" with no
                // ticket. 503 says honestly that the request failed and may be retried.
                // Design note: an HTTP exception in this layer is a shortcut. In stricter DDD,
                // throw your own exception and map it to 503 in the controller layer.
                throw new TicketBusyException(id);
            }
            metrics.lockAcquired();

            // Step 3: check again. Another request may have loaded the ticket between
            // our first read and the moment we got the lock (double-checked locking).
            cached = readCache(flow, id);
            if (cached != null) {
                metrics.hitAfterLock();
                return cached;
            }

            // Step 4: still missing, so this request is the one that loads it
            return loadAndCache(flow, id);
        } catch (RuntimeException e) {
            throw e; // keep the original type, so the 503 above is not wrapped
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt(); // keep the interrupt signal for the caller
            }
            throw new IllegalStateException(e);
        } finally {
            // FIX: the old code always called unlock(), even without owning the lock.
            if (locked) {
                locker.unlock();
            }
        }
    }

    /** Redis GET with timing, so cache time can be compared with database time. */
    private TicketDetail readCache(String flow, Long id) {
        return metrics.redisGet(flow, () -> getTicketDetailFromRedis(id));
    }

    /** Database read with timing, followed by storing the result in Redis. */
    private TicketDetail loadAndCache(String flow, Long id) {
        TicketDetail detail = metrics.dbGet(flow, () -> getTicketDetailFromDb(id));
        if (detail != null) {
            // IMPROVEMENT (not done yet): store with an expiry time (TTL), so that old data
            // cannot stay forever. Add some random seconds, so keys do not expire together.
            redisInfrasService.setObject(genEventItemKey(id), detail);
        }
        // IMPROVEMENT (not done yet): when detail is null, cache a "not found" marker for a
        // short time. Otherwise every request for a missing ID reaches the database.
        return detail;
    }

    private String genEventItemKey(Long itemId) {
        return "PRO_TICKET:ITEM:" + itemId;
    }

    private TicketDetail getTicketDetailFromRedis(Long id) {
        return redisInfrasService.getObject(genEventItemKey(id), TicketDetail.class);
    }

    private TicketDetail getTicketDetailFromDb(Long id) {
        return ticketDetailDomainService.getTicketDetailById(id);
    }
}
