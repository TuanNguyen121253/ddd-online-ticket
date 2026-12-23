package com.ddd.application.service.ticket;

import com.ddd.application.model.TicketDetailDTO;

public interface TicketDetailAppService {
    TicketDetailDTO getTicketDetailByIdL2Cache(Long ticketId);
    TicketDetailDTO getTicketDetailByIdNoCache(Long ticketId);
}
