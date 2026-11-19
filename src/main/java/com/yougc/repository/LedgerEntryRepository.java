package com.yougc.repository;

import com.yougc.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    /** Somme algébrique (DEBIT − CREDIT) : doit toujours valoir 0 pour un paiement. */
    @Query("select coalesce(sum(case when e.direction = com.yougc.enums.LedgerDirection.DEBIT then e.amount "
            + "else -e.amount end), 0) from LedgerEntry e where e.paymentId = :paymentId")
    BigDecimal imbalance(@Param("paymentId") UUID paymentId);

    /** Solde net d'un compte (DEBIT − CREDIT) pour un paiement. */
    @Query("select coalesce(sum(case when e.direction = com.yougc.enums.LedgerDirection.DEBIT then e.amount "
            + "else -e.amount end), 0) from LedgerEntry e where e.paymentId = :paymentId and e.account = :account")
    BigDecimal accountBalance(@Param("paymentId") UUID paymentId, @Param("account") com.yougc.enums.LedgerAccount account);
}
