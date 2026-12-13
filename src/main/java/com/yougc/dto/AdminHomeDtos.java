package com.yougc.dto;

import com.yougc.dto.PerformanceDtos.PerformanceMoney;
import com.yougc.enums.AdminRole;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Accueil de l'administrateur, adapté à son rôle (lecture seule). Seuls les blocs de son rôle sont renseignés : les autres
 * sont absents. Aucun montant n'est additionné entre deux devises.
 */
public final class AdminHomeDtos {

    private AdminHomeDtos() {
    }

    /**
     * @param role       rôle effectif de l'administrateur
     * @param alerts     {@code SUPER} seulement
     * @param finance    {@code FINANCE} seulement
     * @param moderation {@code MODERATION} seulement
     * @param support    {@code SUPPORT} seulement
     * @param growth     tous les rôles
     */
    public record AdminHomeView(AdminRole role, AdminHomeAlerts alerts, AdminHomeFinance finance,
                                AdminHomeModeration moderation, AdminHomeSupport support, AdminHomeGrowth growth) {
    }

    /**
     * Ce qui demande une action ou une vérification : retraits à traiter, litiges ouverts depuis plus de 48 h, analyse
     * antivirus bloquée (fichiers en attente depuis plus de 10 minutes) ou en erreur, paiements au grand livre déséquilibré.
     */
    public record AdminHomeAlerts(long withdrawalsPending, long disputesOver48h, long filesScanStuck, long filesScanError,
                                  long ledgerUnbalanced) {
    }

    /**
     * @param escrow                   parts en séquestre, par devise
     * @param withdrawalsToPay         nombre de retraits demandés
     * @param withdrawalsToPayTotals   total à virer, par devise
     * @param documentsThisMonth       documents émis depuis le début du mois (UTC)
     * @param refundsLast30Days        nombre de remboursements non échoués sur 30 jours
     * @param refundsLast30DaysTotals  montants remboursés sur 30 jours, par devise
     * @param reconciliation           contrôles de cohérence internes
     */
    public record AdminHomeFinance(List<PerformanceMoney> escrow, long withdrawalsToPay,
                                   List<PerformanceMoney> withdrawalsToPayTotals, AdminHomeDocuments documentsThisMonth,
                                   long refundsLast30Days, List<PerformanceMoney> refundsLast30DaysTotals,
                                   AdminHomeReconciliation reconciliation) {
    }

    public record AdminHomeDocuments(long commissionInvoices, long payoutStatements, long withholdingCertificates) {
    }

    /**
     * Rapprochement <b>interne</b> : grand livre, parts en séquestre et retraits. Il ne compare pas la plateforme à son
     * prestataire de paiement (aucun relevé externe n'est importé).
     */
    public record AdminHomeReconciliation(boolean consistent, List<AdminHomeCheck> checks) {
    }

    /**
     * Un contrôle. {@code code} : {@code LEDGER_BALANCED}, {@code ESCROW_MATCHES_SPLITS} ou {@code WITHDRAWALS_HELD}.
     *
     * @param count       éléments en écart (paiements, retraits)
     * @param differences écart par devise (jamais de somme entre devises) ; absent si le contrôle n'en a pas
     */
    public record AdminHomeCheck(String code, boolean ok, long count, List<PerformanceMoney> differences) {
    }

    public record AdminHomeModeration(long creatorsPending, long reportsOpen, long usersSuspendedLast7Days,
                                      long disputesOpen) {
    }

    /**
     * @param averageFirstResponseHours délai moyen (en heures) entre l'ouverture d'un ticket des 30 derniers jours et la
     *                                  première réponse de l'équipe ; absent sans aucun ticket répondu
     * @param firstResponseSamples      nombre de tickets pris en compte dans cette moyenne
     */
    public record AdminHomeSupport(long ticketsAwaitingReply, long mediationsOpen, Double averageFirstResponseHours,
                                   long firstResponseSamples) {
    }

    /** Fenêtre de 30 jours (aujourd'hui inclus, UTC) ; une journée sans événement vaut 0. */
    public record AdminHomeGrowth(List<AdminHomeSignupDay> signups, List<AdminHomeVolumeSeries> paymentVolume,
                                  List<AdminHomeTopBrand> topBrands, List<AdminHomeTopCreator> topCreators) {
    }

    public record AdminHomeSignupDay(LocalDate date, long brands, long creators) {
    }

    /** Volume de paiements encaissés d'une devise, un point par jour. */
    public record AdminHomeVolumeSeries(String currency, List<AdminHomeVolumeDay> days) {
    }

    public record AdminHomeVolumeDay(LocalDate date, BigDecimal amount, long count) {
    }

    /** Marque classée par nombre de paiements encaissés sur 30 jours ; volume par devise. */
    public record AdminHomeTopBrand(java.util.UUID brandId, String name, long payments, List<PerformanceMoney> volume) {
    }

    /** Créateur classé par nombre de parts libérées sur 30 jours. */
    public record AdminHomeTopCreator(java.util.UUID creatorId, String name, long releasedShares, BigDecimal ratingAvg,
                                      int ratingCount) {
    }
}
