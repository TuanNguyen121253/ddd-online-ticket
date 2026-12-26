package com.ddd.application.service.ticket;

import com.ddd.application.model.TicketDetailDTO;

public interface TicketDetailAppService {
    TicketDetailDTO getTicketDetailByIdNoCache(Long ticketId); // get directly from db
    TicketDetailDTO getTicketDetailByIdL2Cache(Long ticketId); // get from cache-aside
    TicketDetailDTO getTicketDetailByIdL2CacheWithDistributedLock(Long ticketId); // use distributed lock on cache then get
    TicketDetailDTO getTicketDetailByIdL1L2CacheWithDistributedLock(Long ticketId); // l1 cache then l2 cache
}
