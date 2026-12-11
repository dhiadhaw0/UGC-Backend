package com.yougc.repository;

import com.yougc.entity.Payment;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

/** Chiffres de fiabilité d'une marque, lus dans les paiements (jamais saisis). */
public interface BrandStatsRepository extends Repository<Payment, UUID> {

    /** Paiements de réservation effectivement encaissés (hors échecs). */
    @Query(value = "select count(*) from payments p where p.brand_id = :brandId and p.booking_id is not null "
            + "and p.paid_at is not null and p.status <> 'FAILED' and p.deleted_at is null", nativeQuery = true)
    long countPaidBookings(@Param("brandId") UUID brandId);

    /** Délai moyen, en secondes, entre la création de la réservation et son paiement (null sans paiement). */
    @Query(value = "select avg(extract(epoch from (p.paid_at - b.created_at))) from payments p "
            + "join bookings b on b.id = p.booking_id where p.brand_id = :brandId and p.paid_at is not null "
            + "and p.status <> 'FAILED' and p.deleted_at is null and b.deleted_at is null", nativeQuery = true)
    Double averagePaymentSeconds(@Param("brandId") UUID brandId);
}
