package com.yougc.repository;

import com.yougc.entity.JobPost;
import com.yougc.enums.JobStatus;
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

public interface JobPostRepository extends JpaRepository<JobPost, UUID>, JpaSpecificationExecutor<JobPost> {

    /** Verrou pessimiste : sérialise l'embauche, la clôture et les candidatures simultanées. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from JobPost j where j.id = :id")
    Optional<JobPost> findByIdForUpdate(@Param("id") UUID id);

    Page<JobPost> findByBrandId(UUID brandId, Pageable pageable);

    Page<JobPost> findByBrandIdAndStatus(UUID brandId, JobStatus status, Pageable pageable);

    long countByBrandIdAndStatusIn(UUID brandId, java.util.Collection<JobStatus> statuses);
}
