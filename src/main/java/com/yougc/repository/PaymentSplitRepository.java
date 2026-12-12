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

    /**
     * Totaux d'un créateur par devise et par statut de part, limités aux paiements réellement encaissés (un paiement
     * {@code PENDING} ou {@code FAILED} n'a rien mis en séquestre). Colonnes : devise, statut, somme des montants, des commissions et des retenues à la source.
     */
    @Query("select p.currency, s.status, sum(s.amount), sum(s.platformFee), sum(s.withholdingAmount) from PaymentSplit s "
            + "join Payment p on p.id = s.paymentId where s.creatorId = :creatorId and p.status in :paidStatuses and not exists (select 1 from BookingMemberPayoutShare f where f.bookingMemberId = coalesce(s.bookingMemberId, s.shareMemberId)) "
            + "group by p.currency, s.status")
    List<Object[]> totalsOf(@Param("creatorId") UUID creatorId,
                            @Param("paidStatuses") java.util.Collection<com.yougc.enums.PaymentStatus> paidStatuses);

    /** Les parts d'un créateur (même périmètre que {@link #totalsOf}), avec le nom de la campagne le cas échéant. */
    @Query(value = "select new com.yougc.dto.EarningsDtos$EarningItem(s.id, p.bookingId, p.ugcCampaignId, p.gratuityId, c.name, s.status, "
            + "s.amount, s.platformFee, s.withholdingAmount, p.currency, s.releasedAt, s.createdAt) from PaymentSplit s "
            + "join Payment p on p.id = s.paymentId left join UgcCampaign c on c.id = p.ugcCampaignId "
            + "where s.creatorId = :creatorId and p.status in :paidStatuses and not exists (select 1 from BookingMemberPayoutShare f where f.bookingMemberId = coalesce(s.bookingMemberId, s.shareMemberId))",
            countQuery = "select count(s) from PaymentSplit s join Payment p on p.id = s.paymentId "
                    + "where s.creatorId = :creatorId and p.status in :paidStatuses and not exists (select 1 from BookingMemberPayoutShare f where f.bookingMemberId = coalesce(s.bookingMemberId, s.shareMemberId))")
    org.springframework.data.domain.Page<com.yougc.dto.EarningsDtos.EarningItem> earningsOf(
            @Param("creatorId") UUID creatorId,
            @Param("paidStatuses") java.util.Collection<com.yougc.enums.PaymentStatus> paidStatuses,
            org.springframework.data.domain.Pageable pageable);

    /** La part de ce créateur est-elle libérée ? (les fichiers RAW ne sont visibles par la marque qu'ensuite) */
    @Query("select count(s) > 0 from PaymentSplit s where s.creatorId = :creatorId and s.status = com.yougc.enums.SplitStatus.RELEASED "
            + "and s.paymentId in (select p.id from Payment p where p.bookingId = :bookingId)")
    boolean isReleased(@Param("bookingId") UUID bookingId, @Param("creatorId") UUID creatorId);
}
