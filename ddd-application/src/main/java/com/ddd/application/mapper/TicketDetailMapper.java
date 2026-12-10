package com.ddd.application.mapper;

import com.ddd.application.model.TicketDetailDTO;
import com.ddd.domain.model.entity.TicketDetail;

public class TicketDetailMapper {

    /**
     * Entity → DTO
     */
    public static TicketDetailDTO toDTO(TicketDetail ticketDetail) {
        if (ticketDetail == null) return null;

        TicketDetailDTO dto = new TicketDetailDTO();
        dto.setId(ticketDetail.getId());
        dto.setName(ticketDetail.getName());
        dto.setStockInitial(ticketDetail.getStockInitial());
        dto.setStockAvailable(ticketDetail.getStockAvailable());
        dto.setStockPrepared(ticketDetail.isStockPrepared());
        dto.setPriceOriginal(ticketDetail.getPriceOriginal().longValue());
        dto.setPriceFlash(ticketDetail.getPriceFlash().longValue());
        dto.setSaleStartTime(ticketDetail.getSaleStartTime());
        dto.setSaleEndTime(ticketDetail.getSaleEndTime());
        dto.setStatus(ticketDetail.getStatus());
        dto.setActivityId(ticketDetail.getActivityId());

        return dto;
    }
}
