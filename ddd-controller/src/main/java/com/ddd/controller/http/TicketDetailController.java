package com.ddd.controller.http;

import com.ddd.application.model.TicketDetailDTO;
import com.ddd.application.service.ticket.TicketDetailAppService;
import com.ddd.controller.model.enums.ResultUtil;
import com.ddd.controller.model.vo.ResultMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/ticket")
public class TicketDetailController {
    // Lớp Response để trả về JSON response
    public static class Response {
        private String status;

        public Response(String status) {
            this.status = status;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }

    // Service from Application Module
    @Autowired
    private TicketDetailAppService ticketDetailAppService;

    @GetMapping("/ping/java")
    public ResponseEntity<Object> ping() throws InterruptedException {
        // Giả lập tác vụ mất thời gian
        Thread.sleep(1000);  // Giống như time.Sleep(1 * time.Second)

        // Trả về response với status OK
        return ResponseEntity.status(HttpStatus.OK)
                .body(new Response("OK"));
    }

    /* endpoints following lecture video */
    /**
     * Get ticket detail: L1 (Guava) -> L2 (Redis) -> distributed lock -> database.
     *
     * @param ticketId
     * @param detailId
     *
     * @return ResultUtil
     */
    @GetMapping("/{ticketId}/detail/{detailId}")
    public ResultMessage<TicketDetailDTO> getTicketDetailById (
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("detailId") Long detailId,
            @RequestParam(name = "version", required = false) Long version
    ) {
        return ResultUtil.data(ticketDetailAppService.getTicketDetailById(detailId, version));
    }

    /* NOTE: Below are custom methods for learning concurrency and cache.
        It uses TicketCacheMetrics to print out cache hit and miss at each layer
    */
    /**
     * Get ticket detail directly from DB
     *
     * @param ticketId
     * @param detailId
     *
     * @return ResultUtil
     */
    @GetMapping("/no-cache/{ticketId}/detail/{detailId}")
    public ResultMessage<TicketDetailDTO> getTicketDetailNoCache (
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("detailId") Long detailId
    ) {
        return ResultUtil.data(ticketDetailAppService.getTicketDetailByIdNoCache(detailId));
    }

    /**
     * Get ticket detail using Redis L2 Cache
     *
     * @param ticketId
     * @param detailId
     *
     * @return ResultUtil
     */
    @GetMapping("/l2-cache/{ticketId}/detail/{detailId}")
    public ResultMessage<TicketDetailDTO> getTicketDetailL2Cache (
        @PathVariable("ticketId") Long ticketId,
        @PathVariable("detailId") Long detailId
    ) {
        return ResultUtil.data(ticketDetailAppService.getTicketDetailByIdL2Cache(detailId));
    }

    /**
     * Get ticket detail: lock using Redisson Distributed Lock on Redis L2 Cache then get ticket detail
     *
     * @param ticketId
     * @param detailId
     *
     * @return ResultUtil
     */
    @GetMapping("/distributed-lock-l2-cache/{ticketId}/detail/{detailId}")
    public ResultMessage<TicketDetailDTO> getTicketDetailByIdL2CacheWithDistributedLock (
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("detailId") Long detailId
    ) {
        return ResultUtil.data(ticketDetailAppService.getTicketDetailByIdL2CacheWithDistributedLock(detailId));
    }

    /**
     * Get ticket detail: L1 (Guava) -> L2 (Redis) -> distributed lock -> database.
     *
     * @param ticketId
     * @param detailId
     *
     * @return ResultUtil
     */
    @GetMapping("/l1-l2-cache/{ticketId}/detail/{detailId}")
    public ResultMessage<TicketDetailDTO> getTicketDetailByIdL1L2CacheWithDistributedLock (
            @PathVariable("ticketId") Long ticketId,
            @PathVariable("detailId") Long detailId
    ) {
        return ResultUtil.data(ticketDetailAppService.getTicketDetailByIdL1L2CacheWithDistributedLock(detailId));
    }
}
