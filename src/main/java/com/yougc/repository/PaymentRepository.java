package com.yougc.repository;

import com.yougc.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /** Le paiement actif d'un booking (les paiements FAILED sont des tentatives annulées). */
    @Query("select p from Payment p where p.bookingId = :bookingId and p.status <> com.yougc.enums.PaymentStatus.FAILED")
    Optional<Payment> findActiveByBookingId(@Param("bookingId") UUID bookingId);

    Optional<Payment> findByStripePaymentIntentId(String paymentIntentId);

    /** Le dépôt actif d'une campagne UGC (les paiements FAILED sont des tentatives annulées). */
    @Query("select p from Payment p where p.ugcCampaignId = :campaignId and p.status <> com.yougc.enums.PaymentStatus.FAILED")
    Optional<Payment> findActiveByUgcCampaignId(@Param("campaignId") UUID campaignId);

    @Query("select p.id from Payment p where p.ugcCampaignId = :campaignId and p.status <> com.yougc.enums.PaymentStatus.FAILED")
    Optional<UUID> findActiveIdByUgcCampaignId(@Param("campaignId") UUID campaignId);

    org.springframework.data.domain.Page<Payment> findByStatus(com.yougc.enums.PaymentStatus status,
                                                               org.springframework.data.domain.Pageable pageable);

    /**
     * Identifiants seuls : on les utilise pour poser le verrou AVANT de charger l'entité (sinon Hibernate garde
     * l'état lu avant le verrou et une opération concurrente provoque un conflit de version).
     */
    @Query("select p.id from Payment p where p.bookingId = :bookingId and p.status <> com.yougc.enums.PaymentStatus.FAILED")
    Optional<UUID> findActiveIdByBookingId(@Param("bookingId") UUID bookingId);

    @Query("select p.id from Payment p where p.stripePaymentIntentId = :paymentIntentId")
    Optional<UUID> findIdByStripePaymentIntentId(@Param("paymentIntentId") String paymentIntentId);

    /** Verrou pessimiste : sérialise libérations, remboursements et traitements de webhooks d'un même paiement. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") UUID id);
}
