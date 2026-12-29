package com.ddd.application.service.cache;

import com.ddd.application.exception.TicketBusyException;
import com.ddd.domain.model.entity.TicketDetail;
import com.ddd.domain.service.TicketDetailDomainService;
import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedLocker;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedService;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Reads ticket detail through up to three levels:
 * L1 (Guava, memory of this instance) -> L2 (Redis, shared by all instances) -> MySQL.
 *
 * <p>There is one method per endpoint, so that load tests can compare the strategies:
 * <ul>
 *   <li>plain cache-aside: Redis, then database</li>
 *   <li>cache-aside with a distributed lock: Redis, lock, database</li>
 *   <li>local cache in front of the locked flow: Guava, Redis, lock, database</li>
 * </ul>
 */
@Service
public class TicketDetailCacheService {

    @Autowired
    private RedisDistributedService redisDistributedService; // Redisson distributed locks
    @Autowired
    private RedisInfrasService redisInfrasService;           // L2 cache (Redis)
    @Autowired
    private TicketDetailDomainService ticketDetailDomainService; // database, through the domain

    /* NOTE: Below are custom methods for learning concurrency and cache.
        It uses TicketCacheMetrics to print out cache hit and miss at each layer
    */
    @Autowired
    private TicketCacheMetrics metrics;                      // counts and timings for load tests
    /**
     * L1 cache. Each application instance has its own copy.
     *
     * <p>Staleness warning: an entry can be up to 10 minutes old, because nothing removes it
     * when the ticket changes. That includes stockAvailable, so never decide a sale from this
     * cache. Shorten the expiry if the displayed stock must be fresher.
     *
     * <p>Cached objects are shared between request threads: do not modify them.
     */
    private final Cache<Long, TicketDetail> ticketDetailLocalCache = CacheBuilder.newBuilder()
            .initialCapacity(10)          // starting size of the internal table, not a limit
            .maximumSize(1000)            // above this number, entries are evicted
            .concurrencyLevel(12)         // hint for how many threads write at the same time
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .recordStats()                // needed for eviction and hit statistics
            .build();

    /** Lets the metrics class report the size and statistics of the L1 cache. */
    @PostConstruct
    void registerLocalCache() {
        metrics.registerLocalCache(ticketDetailLocalCache);
    }

    /** No cache: always reads the database. The baseline for comparison. */
    public TicketDetail getTicketDetail(Long id) {
        return ticketDetailDomainService.getTicketDetailById(id);
    }

    /**
     * Plain cache-aside (lazy loading).
     *
     * <p>Read Redis; on a miss, read the database and store the result in Redis.
     *
     * <p>Known limit (cache stampede): when a popular key is missing, many requests miss at
     * the same moment and all of them read the database.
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
     * Cache-aside protected by a distributed lock: on a missing key, one request loads from
     * the database and the others reuse its result.
     */
    public TicketDetail getTicketDetailByIdL2CacheWithDistributedLock(Long id) {
        return getWithDistributedLock(TicketCacheMetrics.LOCK, id);
    }

    /**
     * L1 (Guava) in front of the locked flow.
     *
     * <p>Purpose: answer hot tickets from memory, which saves a network round trip and
     * reduces the load on Redis.
     *
     * <p>When an L1 entry expires, several requests may reach Redis at the same moment.
     * That is acceptable here, because Redis still holds the value.
     */
    public TicketDetail getTicketDetailByIdL1L2CacheWithDistributedLock(Long id) {
        TicketDetail local = metrics.l1Get(() -> ticketDetailLocalCache.getIfPresent(id));
        if (local != null) {
            metrics.l1Hit();
            return local;
        }
        metrics.l1Miss();

        TicketDetail detail = getWithDistributedLock(TicketCacheMetrics.L1, id);
        if (detail != null) {             // Guava does not accept null values
            ticketDetailLocalCache.put(id, detail);
        }
        return detail;
    }

    /**
     * Shared by both locked flows.
     *
     * @param flow label for the metrics, so each endpoint is counted separately
     * @param id   ticket detail id
     * @throws TicketBusyException if the lock was not obtained in time and Redis is still empty
     */
    private TicketDetail getWithDistributedLock(String flow, Long id) {
        // Step 1: fast path. A cache hit never touches the lock.
        TicketDetail cached = readCache(flow, id);
        if (cached != null) {
            metrics.hit(flow);
            return cached;
        }
        metrics.miss(flow);

        // Step 2: one lock per ticket, so different tickets do not block each other
        RedisDistributedLocker locker = redisDistributedService.getDistributedLock("PRO_LOCK_KEY_ITEM" + id);

        boolean locked = false; // true only if THIS request owns the lock
        try {
            long start = System.nanoTime();
            try {
                // Wait at most 1 s. The lock expires after 5 s, so a crashed instance cannot
                // hold it forever. A database load longer than 5 s would lose the lock early.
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
                // Fail openly instead of returning null. The controller layer maps this to 503.
                throw new TicketBusyException(id);
            }
            metrics.lockAcquired();

            // Step 3: check again. Another request may have loaded the ticket between our
            // first read and the moment we got the lock (double-checked locking).
            cached = readCache(flow, id);
            if (cached != null) {
                metrics.hitAfterLock();
                return cached;
            }

            // Step 4: still missing, so this request loads it
            return loadAndCache(flow, id);
        } catch (RuntimeException e) {
            throw e; // keep the original type, including TicketBusyException
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt(); // keep the interrupt signal for the caller
            }
            throw new IllegalStateException(e);
        } finally {
            if (locked) {
                locker.unlock(); // only the owner unlocks
            }
        }
    }

    /** Redis GET with timing, so cache time can be compared with database time. */
    private TicketDetail readCache(String flow, Long id) {
        return metrics.redisGet(flow,
                () -> redisInfrasService.getObject(genEventItemKey(id), TicketDetail.class));
    }

    /** Database read with timing, followed by storing the result in Redis. */
    private TicketDetail loadAndCache(String flow, Long id) {
        TicketDetail detail = metrics.dbGet(flow,
                () -> ticketDetailDomainService.getTicketDetailById(id));
        if (detail != null) {
            // TODO: store with an expiry time (TTL) plus a few random seconds, so that old
            // data cannot stay forever and keys do not all expire together.
            redisInfrasService.setObject(genEventItemKey(id), detail);
        }
        // TODO: cache "not found" for a short time. Otherwise every request for a missing
        // id reaches the database.
        return detail;
    }

    private String genEventItemKey(Long itemId) {
        return "PRO_TICKET:ITEM:" + itemId;
    }
}