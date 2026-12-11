package com.yougc.repository;

import com.yougc.entity.GigOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface GigOrderRepository extends JpaRepository<GigOrder, UUID> {

    long countByGigId(UUID gigId);
}
