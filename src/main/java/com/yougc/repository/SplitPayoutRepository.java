package com.yougc.repository;

import com.yougc.dto.AgencyDtos.AgencyPayoutView;
import com.yougc.entity.SplitPayout;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SplitPayoutRepository extends JpaRepository<SplitPayout, UUID> {

    List<SplitPayout> findByPaymentSplitId(UUID paymentSplitId);

    /** Ce qu'un créateur a reçu en tant que membre d'une agence (parts libérées uniquement). */
    @Query(value = "select new com.yougc.dto.AgencyDtos$AgencyPayoutView(o.id, p.bookingId, o.gross, o.platformFee, "
            + "o.withholdingAmount, (o.gross - o.platformFee - o.withholdingAmount), p.currency, s.releasedAt, o.createdAt) from SplitPayout o "
            + "join PaymentSplit s on s.id = o.paymentSplitId join Payment p on p.id = s.paymentId "
            + "where o.creatorId = :creatorId",
            countQuery = "select count(o) from SplitPayout o where o.creatorId = :creatorId")
    Page<AgencyPayoutView> payoutsOf(@Param("creatorId") UUID creatorId, Pageable pageable);
}
