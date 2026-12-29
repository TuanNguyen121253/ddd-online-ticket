package com.ddd.application.service.ticket.impl;

import com.ddd.application.mapper.TicketDetailMapper;
import com.ddd.application.model.TicketDetailDTO;
import com.ddd.application.model.cache.TicketDetailCache;
import com.ddd.application.service.cache.TicketDetailCacheService;
import com.ddd.application.service.cache.TicketDetailCacheServiceRefactor;
import com.ddd.application.service.ticket.TicketDetailAppService;
import com.ddd.domain.model.entity.TicketDetail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
/* @Service must be here for a multi-module DDD Spring Boot project to avoid below error
    ***************************
    APPLICATION FAILED TO START
    ***************************

    Description:

    Field ticketDetailAppService in com.ddd.controller.http.TicketDetailController required a bean of type
    'com.ddd.application.service.ticket.TicketDetailAppService' that could not be found.
 */
public class TicketDetailAppServiceImpl implements TicketDetailAppService  {
    @Autowired
    TicketDetailCacheService ticketDetailCacheService;
    @Autowired
    TicketDetailCacheServiceRefactor ticketDetailCacheServiceRefactor;

    /* endpoints following lecture video */

    @Override
    public TicketDetailDTO getTicketDetailById(Long ticketId, Long version) {
        TicketDetailCache ticketDetailCache = ticketDetailCacheServiceRefactor.getTicketDetailById(ticketId, version);
        // mapper to DTO and return
        TicketDetailDTO ticketDetailDTO = TicketDetailMapper.mapperToTicketDetailDTO(ticketDetailCache.getTicketDetail());
        // set version
        ticketDetailDTO.setVersion(ticketDetailCache.getVersion());
        return ticketDetailDTO;
    }

    @Override
    public TicketDetailDTO getTicketDetailById(Long ticketId) {
        TicketDetail ticketDetail = ticketDetailCacheService.getTicketDetailByIdL1L2CacheWithDistributedLock(ticketId);
        // mapper to DTO and return
        return TicketDetailMapper.mapperToTicketDetailDTO(ticketDetail);
    }

    /* NOTE: Below are custom methods for learning concurrency and cache.
        It uses TicketCacheMetrics to print out cache hit and miss at each layer
    */
    @Override
    public TicketDetailDTO getTicketDetailByIdNoCache(Long ticketId) {
        TicketDetail ticketDetail = ticketDetailCacheService.getTicketDetail(ticketId);
        // mapper to DTO
        TicketDetailDTO ticketDetailDTO = TicketDetailMapper.toDTO(ticketDetail);
        return ticketDetailDTO;
    }

    @Override
    public TicketDetailDTO getTicketDetailByIdL2Cache(Long ticketId) {
        TicketDetail ticketDetail = ticketDetailCacheService.getTicketDetailL2Cache(ticketId);
        // mapper to DTO
        TicketDetailDTO ticketDetailDTO = TicketDetailMapper.toDTO(ticketDetail);
        return ticketDetailDTO;
    }

    @Override
    public TicketDetailDTO getTicketDetailByIdL2CacheWithDistributedLock(Long ticketId) {
        TicketDetail ticketDetail = ticketDetailCacheService.getTicketDetailByIdL2CacheWithDistributedLock(ticketId);
        // mapper to DTO
        TicketDetailDTO ticketDetailDTO = TicketDetailMapper.toDTO(ticketDetail);
        return ticketDetailDTO;
    }

    @Override
    public TicketDetailDTO getTicketDetailByIdL1L2CacheWithDistributedLock(Long ticketId) {
        TicketDetail ticketDetail = ticketDetailCacheService.getTicketDetailByIdL1L2CacheWithDistributedLock(ticketId);
        // mapper to DTO
        TicketDetailDTO ticketDetailDTO = TicketDetailMapper.toDTO(ticketDetail);
        return ticketDetailDTO;
    }
}
