package com.yougc.repository;

import com.yougc.entity.Brief;
import com.yougc.enums.BriefStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BriefRepository extends JpaRepository<Brief, UUID>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<Brief> {

    Optional<Brief> findByIdAndBrandId(UUID id, UUID brandId);

    Page<Brief> findByBrandId(UUID brandId, Pageable pageable);

    Page<Brief> findByBrandIdAndStatus(UUID brandId, BriefStatus status, Pageable pageable);
}
