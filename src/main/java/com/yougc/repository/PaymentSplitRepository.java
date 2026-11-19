package com.yougc.repository;

import com.yougc.entity.PaymentSplit;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentSplitRepository extends JpaRepository<PaymentSplit, UUID> {

    List<PaymentSplit> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    Optional<PaymentSplit> findByPaymentIdAndCreatorId(UUID paymentId, UUID creatorId);

    List<PaymentSplit> findByPaymentIdIn(java.util.Collection<UUID> paymentIds);

    /** La part de ce créateur est-elle libérée ? (les fichiers RAW ne sont visibles par la marque qu'ensuite) */
    @Query("select count(s) > 0 from PaymentSplit s where s.creatorId = :creatorId and s.status = com.yougc.enums.SplitStatus.RELEASED "
            + "and s.paymentId in (select p.id from Payment p where p.bookingId = :bookingId)")
    boolean isReleased(@Param("bookingId") UUID bookingId, @Param("creatorId") UUID creatorId);
}
