package com.ddd.application.service.ticket;

import com.ddd.application.model.TicketDetailDTO;

public interface TicketDetailAppService {
    /* endpoints following lecture video */
    TicketDetailDTO getTicketDetailById(Long ticketId, Long version); // Client-carried monotonical version
    TicketDetailDTO getTicketDetailById(Long ticketId); // Naive multi-level cache without version

    /* NOTE: Below are custom methods for learning concurrency and cache.
        It uses TicketCacheMetrics to print out cache hit and miss at each layer
    */
    TicketDetailDTO getTicketDetailByIdNoCache(Long ticketId); // get directly from db
    TicketDetailDTO getTicketDetailByIdL2Cache(Long ticketId); // get from cache-aside
    TicketDetailDTO getTicketDetailByIdL2CacheWithDistributedLock(Long ticketId); // use distributed lock on cache then get
    TicketDetailDTO getTicketDetailByIdL1L2CacheWithDistributedLock(Long ticketId); // l1 cache then l2 cache
}
