package com.ddd.domain.repository;

import com.ddd.domain.model.entity.TicketDetail;

import java.util.Optional;

/* There should be implementation class of TicketDetailRepository in Infrastructure module */
public interface TicketDetailRepository {
    /**
     * Tìm TicketDetail theo ID
     * @param id
     * @return Optional chứa TicketDetail
     */
    Optional<TicketDetail> findById(Long id);
}
