package com.yougc.repository;

import com.yougc.entity.Delivery;
import com.yougc.enums.DeliveryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    List<Delivery> findByBookingIdOrderByCreatedAtAsc(UUID bookingId);

    Optional<Delivery> findByBookingIdAndCreatorId(UUID bookingId, UUID creatorId);

    /** Verrou pessimiste : l'approbation manuelle et l'approbation automatique ne peuvent pas se croiser. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Delivery d where d.id = :id")
    Optional<Delivery> findByIdForUpdate(@Param("id") UUID id);

    @Query("select d.id from Delivery d where d.status = com.yougc.enums.DeliveryStatus.UNDER_REVIEW and d.submittedAt <= :cutoff")
    List<UUID> findIdsUnderReviewSince(@Param("cutoff") Instant cutoff);

    List<Delivery> findByStatusIn(Collection<DeliveryStatus> statuses);
}
