package com.ddd.infrastructure.persistence.repository;

import com.ddd.domain.repository.HiDomainRepository;
import org.springframework.stereotype.Service;

@Service
public class HiInfrasRepositoryImpl implements HiDomainRepository {
    @Override
    public String sayHi() {
        return "Welcome to Infrastructure > Persistence > Repository";
    }
}
