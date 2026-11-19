package com.yougc.service;

import com.yougc.entity.LedgerEntry;
import com.yougc.entity.Payment;
import com.yougc.enums.LedgerAccount;
import com.yougc.enums.LedgerDirection;
import com.yougc.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Grand livre interne en partie double, append-only. Chaque mouvement écrit DEUX lignes de même montant :
 * un CREDIT sur le compte d'où part l'argent et un DEBIT sur le compte qui le reçoit ; la somme algébrique
 * (DEBIT − CREDIT) d'un paiement vaut donc toujours 0.
 * <pre>
 * Paiement  : BRAND  → ESCROW
 * Libération: ESCROW → CREATOR (net) et ESCROW → PLATFORM (commission)
 * Remboursement: ESCROW → BRAND
 * </pre>
 * Doit être appelé dans la transaction de l'opération financière (MANDATORY) : pas de statut sans écriture.
 */
@Service
public class LedgerService {

    private final LedgerEntryRepository entries;

    public LedgerService(LedgerEntryRepository entries) {
        this.entries = entries;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void move(Payment payment, LedgerAccount from, LedgerAccount to, BigDecimal amount, String memo) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("ledger amount must be positive: " + amount);
        }
        if (from == to) {
            throw new IllegalArgumentException("ledger movement needs two different accounts");
        }
        entries.save(new LedgerEntry(payment.getId(), from, LedgerDirection.CREDIT, amount, payment.getCurrency(), memo));
        entries.save(new LedgerEntry(payment.getId(), to, LedgerDirection.DEBIT, amount, payment.getCurrency(), memo));
    }

    /** Garde-fou : le grand livre d'un paiement doit être équilibré. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void assertBalanced(UUID paymentId) {
        entries.flush();
        BigDecimal imbalance = entries.imbalance(paymentId);
        if (imbalance.signum() != 0) {
            throw new IllegalStateException("Ledger of payment " + paymentId + " is unbalanced by " + imbalance);
        }
    }

    /** Solde d'un compte pour un paiement (DEBIT − CREDIT) : ex. ESCROW = fonds encore en séquestre. */
    @Transactional(readOnly = true)
    public BigDecimal balanceOf(UUID paymentId, LedgerAccount account) {
        return entries.accountBalance(paymentId, account);
    }
}
