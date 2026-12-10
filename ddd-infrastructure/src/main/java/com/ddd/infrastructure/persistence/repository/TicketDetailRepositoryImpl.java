package com.ddd.infrastructure.persistence.repository;

import com.ddd.domain.model.entity.TicketDetail;
import com.ddd.domain.repository.TicketDetailRepository;
import com.ddd.infrastructure.persistence.mapper.TicketDetailJPAMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@Slf4j
public class TicketDetailRepositoryImpl implements TicketDetailRepository {

    @Autowired
    private TicketDetailJPAMapper ticketDetailJPAMapper;

    @Override
    public Optional<TicketDetail> findById(Long id) {
        log.info("$$$$ TicketDetailRepositoryImpl: TicketDetail findById {}", id);
        return ticketDetailJPAMapper.findById(id);
    }
}
