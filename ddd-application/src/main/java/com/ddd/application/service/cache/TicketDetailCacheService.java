package com.ddd.application.service.cache;

import com.ddd.domain.model.entity.TicketDetail;
import com.ddd.domain.service.TicketDetailDomainService;
import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
@Slf4j
public class TicketDetailCacheService {
    @Autowired
    private RedisDistributedService redisDistributedService;
    @Autowired // Khai bao cache
    private RedisInfrasService redisInfrasService;
    @Autowired
    private TicketDetailDomainService ticketDetailDomainService;

    public TicketDetail getTicketDetail(Long id) {
        return ticketDetailDomainService.getTicketDetailById(id);
    }

    public TicketDetail getTicketDetailL2Cache(Long ticketId) {
        // 1. get ticket item by redis
        TicketDetail ticketDetail = redisInfrasService.getObject(genEventItemKey(ticketId), TicketDetail.class);
        // 2. YES -> Hit cache
        if (Objects.nonNull(ticketDetail)) {
//            log.info("Redis CACHE Hit {}, {}", ticketId, ticketDetail);
            return ticketDetail;
        }
        // 3. If NO --> Missing cache. Get data from DBS
        ticketDetail = ticketDetailDomainService.getTicketDetailById(ticketId);
//        log.info("FROM DBS {}, {}, {}", id, version, ticketDetail);

        // 5. check  ticketitem and set redis caches
        if(Objects.nonNull(ticketDetail)) { // Nói sau khi code xong: Code nay co van de -> Gia su ticketItem lay ra tu dbs null thi sao, query mãi
            redisInfrasService.setObject(genEventItemKey(ticketId), ticketDetail);
        }
        return ticketDetail;
    }

    private String genEventItemKey(Long itemId) {
        return "PRO_TICKET:ITEM:" + itemId;
    }
}
