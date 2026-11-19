package com.yougc.repository;

import com.yougc.entity.PaymentSplit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentSplitRepository extends JpaRepository<PaymentSplit, UUID> {

    List<PaymentSplit> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    Optional<PaymentSplit> findByPaymentIdAndCreatorId(UUID paymentId, UUID creatorId);
}
