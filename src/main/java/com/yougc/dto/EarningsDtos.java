package com.yougc.dto;

import com.yougc.enums.EarningSource;
import com.yougc.enums.SplitStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Gains d'un créateur : lecture seule, calculée par le serveur (l'application n'additionne rien). */
public final class EarningsDtos {

    private EarningsDtos() {
    }

    /**
     * Totaux dans UNE devise (jamais de somme entre devises).
     *
     * @param inEscrow     parts payées par la marque et encore en séquestre (montant brut : la commission est fixée à la libération)
     * @param released     montant net déjà versé au créateur (après commission)
     * @param platformFees commission retenue sur les parts libérées
     * @param refunded     parts remboursées à la marque (jamais versées)
     */
    public record EarningsTotal(String currency, BigDecimal inEscrow, BigDecimal released, BigDecimal platformFees,
                                BigDecimal refunded) {
    }

    /**
     * Une part du créateur. {@code platformFee} et {@code netAmount} ne sont renseignés qu'une fois la part libérée.
     */
    public record EarningItem(UUID splitId, EarningSource source, UUID bookingId, UUID campaignId, String campaignName,
                              SplitStatus status, BigDecimal amount, BigDecimal platformFee, BigDecimal netAmount,
                              String currency, Instant releasedAt, Instant createdAt) {

        /** Constructeur de la requête JPQL : la source, la commission et le net se déduisent des colonnes. */
        public EarningItem(UUID splitId, UUID bookingId, UUID campaignId, String campaignName, SplitStatus status,
                           BigDecimal amount, BigDecimal fee, String currency, Instant releasedAt, Instant createdAt) {
            this(splitId, bookingId != null ? EarningSource.BOOKING : EarningSource.CAMPAIGN, bookingId, campaignId,
                    campaignName, status, amount, status == SplitStatus.RELEASED ? fee : null,
                    status == SplitStatus.RELEASED ? amount.subtract(fee) : null, currency, releasedAt, createdAt);
        }
    }

    public record EarningsView(List<EarningsTotal> totals, PageResponse<EarningItem> items) {
    }
}
