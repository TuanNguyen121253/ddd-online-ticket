package com.ddd.application.service.cache;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.ddd.application.model.cache.TicketDetailCache;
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
    private final static Cache<Long, TicketDetailCache> ticketDetailLocalCache = CacheBuilder.newBuilder()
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
     * Retrieves ticket details using multi-level cache-aside with
     * client-carried minimum-version validation.
     *
     * Cache hierarchy:
     * - L1: Guava local in-memory cache
     * - L2: Redis distributed cache
     * - L3: Database (system of record)
     *
     * The client version represents the most recent version previously
     * observed by the client, not necessarily the latest database version.
     *
     * This mechanism aims to provide monotonic reads within a client session
     * while minimizing unnecessary Redis and database requests.
     *
     * @param ticketId      unique identifier of the ticket
     * @param clientVersion latest version previously observed by the client;
     *                      null if no previous version is provided
     * @return ticket details with cache version metadata
     */
    public TicketDetailCache getTicketDetailById(
            Long ticketId,
            Long clientVersion) {

        if (ticketId == null) {
            return null;
        }

        // Step 1: Retrieve ticket details from L1 (Guava local cache).
        TicketDetailCache localCache = getTicketDetailLocalCache(ticketId);

        // Case 1: L1 cache miss.
        // No ticket data exists in the local cache, or the entry has expired.
        // Fall back to L2 (Redis), then the database if necessary.
        if (localCache == null) {
            return getTicketDetailDistributedCache(ticketId);
        }

        Long localVersion = localCache.getVersion();

        // Case 2: Client has not provided a version.
        // This may be the client's first request or a request without
        // previously observed version information.
        //
        // Since the client has no minimum-version requirement,
        // return the available L1 cache without accessing Redis.
        //
        // Note: The local data may still be stale compared to Redis
        // or the database.
        if (clientVersion == null) {
            log.debug(
                    "L1 CACHE HIT - NO CLIENT VERSION: " +
                            "ticketId={}, localVersion={}",
                    ticketId, localVersion
            );

            return localCache;
        }

        // Case 3: Client version equals local version.
        // The client has already observed this version.
        //
        // Example: clientVersion=42, localVersion=42.
        //
        // Returning L1 does not move the client backward.
        // No Redis request is necessary to satisfy the client's
        // minimum-version requirement.
        if (clientVersion.equals(localVersion)) {
            log.debug(
                    "L1 CACHE HIT - SAME VERSION: " +
                            "ticketId={}, clientVersion={}, localVersion={}",
                    ticketId, clientVersion, localVersion
            );

            return localCache;
        }

        // Case 4: Local version is newer than client version.
        // This application instance already contains a newer snapshot
        // than the one previously observed by the client.
        //
        // Example: clientVersion=42, localVersion=43.
        //
        // Return the newer local data without accessing Redis.
        // The client should remember version 43 for subsequent requests.
        if (localVersion > clientVersion) {
            log.debug(
                    "L1 CACHE HIT - NEWER LOCAL VERSION: " +
                            "ticketId={}, clientVersion={}, localVersion={}",
                    ticketId, clientVersion, localVersion
            );

            return localCache;
        }

        // Case 5: Local version is older than client version.
        // The client has previously observed a newer snapshot, possibly
        // through another application instance.
        //
        // Example: clientVersion=43, localVersion=42.
        //
        // Returning L1 would cause a non-monotonic read, where the client
        // observes an older version than it has already seen.
        //
        // Reject the stale local entry and fall back to L2 (Redis).
        log.debug(
                "L1 CACHE STALE - REFRESH FROM L2: " +
                        "ticketId={}, clientVersion={}, localVersion={}",
                ticketId, clientVersion, localVersion
        );

        return getTicketDetailDistributedCache(ticketId);
    }

    /**
     * get ticket from database
     */
    public TicketDetailCache getTicketDetailDatabase(Long ticketId) {
        RedisDistributedLocker locker = redisDistributedService.getDistributedLock(genEventItemKeyLock(ticketId));
        try {
            // 1 - Tao lock
            boolean isLock = locker.tryLock(1, 5, TimeUnit.SECONDS);
            // Lưu ý: Cho dù thành công hay không cũng phải unLock, bằng mọi giá.
            if (!isLock) {
                return null; // return retry
            }
            // Get cache
            TicketDetailCache ticketDetailCache = redisInfrasService.getObject(genEventItemKey(ticketId), TicketDetailCache.class);
            // 2. YES
            if (ticketDetailCache != null) {
                return ticketDetailCache;
            }
            TicketDetail ticketDetail = ticketDetailDomainService.getTicketDetailById(ticketId);
            ticketDetailCache = new TicketDetailCache().withTicketDetail(ticketDetail).withVersion(System.currentTimeMillis());
            // set data to distributed cache
            redisInfrasService.setObject(genEventItemKey(ticketId), ticketDetailCache);
            return ticketDetailCache;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }finally {
            locker.unlock();
        }
    }

    /**
     * get ticket from distributed cache
     */
    public TicketDetailCache getTicketDetailDistributedCache(Long ticketId) {
        // 1 - get data
        TicketDetailCache ticketDetailCache = redisInfrasService.getObject(genEventItemKey(ticketId), TicketDetailCache.class);
        if(ticketDetailCache == null){
            log.info("GET TICKET FROM DISTRIBUTED LOCK");
            ticketDetailCache = getTicketDetailDatabase(ticketId);
        }
        // 2 - put data to local cache
        // lock()
        ticketDetailLocalCache.put(ticketId, ticketDetailCache); //.. consistency cache
        // unLock()
        log.info("GET TICKET FROM DISTRIBUTED CACHE | {}", ticketDetailCache.getTicketDetail().getStockAvailable());
        return ticketDetailCache;
    }

    /**
     * get ticket from local cache
     */
    public TicketDetailCache getTicketDetailLocalCache(Long ticketId) {
        // get cache from GUAVA
        // get cache from Caffein
        return ticketDetailLocalCache.getIfPresent(ticketId);
    }

    private String genEventItemKey(Long ticketId) {
        return "PRO_TICKET:ITEM:" + ticketId;
    }

    private String genEventItemKeyLock(Long ticketId) {
        return "PRO_LOCK_KEY_ITEM" + ticketId;
    }
}
