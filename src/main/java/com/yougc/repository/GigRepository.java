package com.yougc.repository;

import com.yougc.entity.Gig;
import com.yougc.enums.GigStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface GigRepository extends JpaRepository<Gig, UUID>, JpaSpecificationExecutor<Gig> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Gig g where g.id = :id")
    Optional<Gig> findByIdForUpdate(@Param("id") UUID id);

    Page<Gig> findByCreatorId(UUID creatorId, Pageable pageable);

    Page<Gig> findByCreatorIdAndStatus(UUID creatorId, GigStatus status, Pageable pageable);
}
