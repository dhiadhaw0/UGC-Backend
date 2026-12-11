package com.yougc.repository;

import com.yougc.entity.Dispute;
import com.yougc.enums.DisputeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface DisputeRepository extends JpaRepository<Dispute, UUID> {

    boolean existsByBookingIdAndStatusIn(UUID bookingId, Collection<DisputeStatus> statuses);

    java.util.List<Dispute> findByBookingIdOrderByCreatedAtDesc(UUID bookingId);

    java.util.List<Dispute> findByCampaignCreatorIdOrderByCreatedAtDesc(UUID campaignCreatorId);

    boolean existsByCampaignCreatorIdAndStatusIn(UUID campaignCreatorId, Collection<DisputeStatus> statuses);

    Page<Dispute> findByStatusIn(Collection<DisputeStatus> statuses, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Dispute d where d.id = :id")
    Optional<Dispute> findByIdForUpdate(@Param("id") UUID id);
}
