package com.yougc.dto;

import com.yougc.enums.CampaignStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Tableaux de bord de performance (lecture seule, calculés par le serveur : l'application n'additionne ni ne compare rien).
 * Aucun montant n'est jamais additionné entre deux devises.
 */
public final class PerformanceDtos {

    private PerformanceDtos() {
    }

    /** Un montant dans UNE devise. */
    public record PerformanceMoney(String currency, BigDecimal amount) {
    }

    /** Note moyenne (1 à 5, une décimale) et nombre d'avis ; {@code average} est nul sans avis. */
    public record PerformanceRating(BigDecimal average, long count) {
    }

    /** Un mois (« 2026-11 ») dans une devise : montant et nombre d'éléments (paiements ou parts libérées). */
    public record PerformanceMonth(String month, String currency, BigDecimal amount, long count) {
    }

    /** Compteurs de réservations (productions, missions, services, devis). */
    public record BookingCounts(long total, long active, long completed, long cancelled, long disputed) {
    }

    /**
     * Une campagne UGC, pour les comparer entre elles. {@code roi}, {@code cpm} et {@code engagementRate} sont nuls sans
     * contenu mesuré ; les formules sont celles de l'écran de statistiques de la campagne.
     */
    public record CampaignPerformanceRow(UUID campaignId, String name, CampaignStatus status, String currency,
                                         BigDecimal budgetTotal, LocalDate startDate, int creatorsTotal, int creatorsReporting,
                                         long views, BigDecimal engagementRate, BigDecimal reportedSpend, BigDecimal cpm,
                                         BigDecimal roi, BigDecimal reachAchievedPercent) {
    }

    /**
     * Tableau de bord d'une marque.
     *
     * @param spend       argent engagé dans des réservations et des campagnes (paiements encaissés, hors remboursés), par devise
     * @param monthly     les 12 derniers mois, du plus ancien au plus récent (les mois sans paiement sont absents)
     * @param campaigns   les 24 campagnes UGC les plus récentes, pour comparaison
     * @param averageRoi  moyenne des ROI mesurés (campagnes avec au moins un contenu mesuré), nulle sinon
     */
    public record BrandPerformanceView(BookingCounts bookings, long ugcCampaigns, List<PerformanceMoney> spend,
                                       PerformanceRating rating, List<PerformanceMonth> monthly,
                                       List<CampaignPerformanceRow> campaigns, BigDecimal averageRoi) {
    }

    /**
     * Tableau de bord d'un créateur.
     *
     * @param net         net déjà versé (après commission et retenue à la source), par devise
     * @param monthly     les 12 derniers mois de parts libérées (net), du plus ancien au plus récent
     * @param ugcViews    vues cumulées de ses contenus de campagne (dernière mesure de chaque contenu)
     * @param ugcEngagementRate engagement moyen de ses contenus mesurés, nul sans mesure
     */
    public record CreatorPerformanceView(BookingCounts bookings, long ugcCampaignsDone, List<PerformanceMoney> net,
                                         PerformanceRating rating, List<PerformanceMonth> monthly, long ugcViews,
                                         BigDecimal ugcEngagementRate) {
    }
}
