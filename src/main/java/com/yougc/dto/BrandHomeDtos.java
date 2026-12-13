package com.yougc.dto;

import com.yougc.dto.PerformanceDtos.PerformanceMoney;
import com.yougc.enums.CalendarItemKind;
import com.yougc.enums.CampaignStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Synthèse de l'accueil d'une marque (lecture seule, calculée par le serveur : l'application n'additionne, ne compare ni ne
 * classe rien). Aucun montant n'est jamais additionné entre deux devises.
 */
public final class BrandHomeDtos {

    private BrandHomeDtos() {
    }

    /**
     * Ce qui attend la marque, en nombres. Chaque compteur se retrouve dans l'écran correspondant (même règle que lui) :
     * livraisons à valider (réservations), contenus de campagne à relire, candidatures à examiner, devis reçus à décider,
     * réservations prêtes à payer, contrats encore à l'état de brouillon (à signer et à proposer), rendez-vous dans les 24 h.
     */
    public record BrandTodoCounts(long deliveriesToReview, long contentsToReview, long applicationsToReview, long quotesOffered,
                                  long bookingsToPay, long contractsToSign, long meetingsNext24h) {
    }

    /** L'échéance la plus proche : rendez-vous, jalon, tâche ou tournage (mêmes lignes que le calendrier). */
    public record HomeNextDeadline(CalendarItemKind kind, UUID itemId, UUID bookingId, String bookingTitle, String title,
                                   LocalDate date, Instant startsAt) {
    }

    /**
     * La campagne UGC en cours (ACTIVE ou en revue) la plus récente. {@code committedPercent} = part du budget déjà engagée
     * (arrondie à l'entier inférieur) ; {@code budgetAlert} vaut vrai à partir de 80 %. ROI, engagement et vues sont ceux de
     * l'écran de statistiques de la campagne et sont omis sans mesure.
     */
    public record HomeLiveCampaign(UUID id, String name, CampaignStatus status, String currency, BigDecimal budgetTotal,
                                   BigDecimal committedAmount, int committedPercent, boolean budgetAlert, int creatorsExpected,
                                   int creatorsDelivered, int creatorsReporting, long views, BigDecimal roi, BigDecimal engagementRate) {
    }

    /**
     * Le contenu qui a le plus de vues parmi les campagnes de la marque. {@code thumbnailUrl} n'existe que pour une image
     * approuvée dont l'analyse antivirus est saine (jamais pour une vidéo : aucune vignette n'est générée).
     */
    public record HomeBestContent(UUID campaignId, String campaignName, UUID campaignCreatorId, String creatorName, long views,
                                  BigDecimal engagementRate, String postUrl, String thumbnailUrl) {
    }

    /**
     * Accueil de la marque. {@code escrow} = fonds actuellement protégés en séquestre, par devise (productions et campagnes,
     * ni abonnement ni pourboire) ; {@code escrowPayments} = nombre de paiements concernés.
     */
    public record BrandHomeView(BrandTodoCounts todo, HomeNextDeadline nextDeadline, List<PerformanceMoney> escrow,
                                long escrowPayments, HomeLiveCampaign liveCampaign, HomeBestContent bestContent) {
    }
}
