package com.yougc.repository;

import com.yougc.entity.JobApplication;
import com.yougc.enums.ApplicationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobApplicationRepository extends JpaRepository<JobApplication, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from JobApplication a where a.id = :id")
    Optional<JobApplication> findByIdForUpdate(@Param("id") UUID id);

    Optional<JobApplication> findByJobIdAndCreatorId(UUID jobId, UUID creatorId);

    List<JobApplication> findByJobIdOrderByCreatedAtDesc(UUID jobId);

    List<JobApplication> findByJobIdAndIdNot(UUID jobId, UUID id);

    Page<JobApplication> findByCreatorId(UUID creatorId, Pageable pageable);

    Page<JobApplication> findByCreatorIdAndStatus(UUID creatorId, ApplicationStatus status, Pageable pageable);

    List<JobApplication> findByJobIdIn(Collection<UUID> jobIds);

    @Query("select count(a) from JobApplication a where a.jobId = :jobId and a.status <> com.yougc.enums.ApplicationStatus.WITHDRAWN")
    long countActiveByJob(@Param("jobId") UUID jobId);

    List<JobApplication> findByCreatorIdAndJobIdIn(UUID creatorId, Collection<UUID> jobIds);
}
