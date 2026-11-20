package com.yougc.dto;

import com.yougc.enums.CampaignObjective;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.CreatorTier;
import com.yougc.enums.DeliverableStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.InsightSource;
import com.yougc.enums.MediaType;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.ShippingStatus;
import com.yougc.enums.SocialPlatform;
import com.yougc.enums.SplitStatus;
import com.yougc.enums.TagType;
import com.yougc.enums.UgcBriefSource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTO des campagnes UGC (M12), de la logistique (M14) et de l'escrow par créateur de campagne. */
public final class UgcDtos {

    private UgcDtos() {
    }

    // ------------------------------------------------------------------ profil UGC et taxonomie

    public record NamedRef(UUID id, String name) {
    }

    public record TagView(UUID id, TagType type, String value) {
    }

    public record TaxonomyView(List<NamedRef> categories, List<TagView> tags) {
    }

    /** PUT /creators/me/ugc-profile : les scores de performance et de fiabilité ne sont jamais modifiables. */
    public record UgcProfileUpdate(
            @NotBlank @Size(max = 100) String handle,
            @NotNull SocialPlatform platform,
            @NotNull @Min(0) Long avgViews,
            @NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) BigDecimal engagementRate,
            @DecimalMin("0") @DecimalMax("100") BigDecimal postingFrequency,
            @Size(max = 50) Map<@Pattern(regexp = "^[A-Z]{2}$", message = "must be an ISO country code") String, @DecimalMin("0") @DecimalMax("1") Double> audienceGeo,
            @Size(max = 20) Map<@Size(max = 20) String, @DecimalMin("0") @DecimalMax("1") Double> audienceAge,
            @Size(max = 10) Map<@Size(max = 20) String, @DecimalMin("0") @DecimalMax("1") Double> audienceGender,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal pricePerVideo,
            Boolean acceptsGifted,
            Boolean acceptsPaid,
            @Size(max = 5) List<@NotNull UUID> categoryIds,
            @Size(max = 15) List<@NotNull UUID> tagIds) {
    }

    public record UgcProfileView(UUID id, UUID creatorId, String handle, SocialPlatform platform, CreatorTier tier,
                                 long avgViews, BigDecimal engagementRate, BigDecimal postingFrequency,
                                 Map<String, Double> audienceGeo, Map<String, Double> audienceAge,
                                 Map<String, Double> audienceGender, BigDecimal performanceScore,
                                 BigDecimal reliabilityScore, BigDecimal acceptanceRate, Integer deliveryTimeDays,
                                 BigDecimal pricePerVideo, boolean acceptsGifted, boolean acceptsPaid,
                                 List<NamedRef> categories, List<TagView> tags) {
    }

    // ------------------------------------------------------------------ assistant de création

    /**
     * POST /ugc/campaigns et PUT /ugc/campaigns/{id} : les 7 étapes de l'assistant (objectif, produit, audience,
     * formats, budget, ton, calendrier). Au moins un de {@code targetReach}, {@code budgetTotal} et
     * {@code expectedCreators} est fourni : les deux autres sont calculés à partir du vivier de créateurs.
     */
    public record CampaignRequest(
            @NotBlank @Size(max = 200) String name,
            @NotNull CampaignObjective objective,
            @NotBlank @Size(max = 100) String productType,
            @Size(max = 4000) String productDescription,
            @Positive Long targetReach,
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal budgetTotal,
            @Min(1) Integer expectedCreators,
            LocalDate startDate,
            LocalDate endDate,
            @Size(max = 50) String tone,
            @Size(max = 3) List<@NotNull SocialPlatform> platforms,
            @Size(max = 20) List<@Pattern(regexp = "^[A-Z]{2}$", message = "must be an ISO country code") String> targetCountries,
            @Size(max = 10) List<@NotBlank @Size(max = 50) String> formats,
            Boolean shipsProduct) {
    }

    /** POST /ugc/campaigns/estimate : calcul sans enregistrement. */
    public record PlanRequest(@Positive Long targetReach, @Positive @Digits(integer = 10, fraction = 2) BigDecimal budgetTotal,
                              @Min(1) Integer expectedCreators) {
    }

    public record PlanView(int expectedCreators, BigDecimal budgetTotal, long estimatedReach, BigDecimal avgPricePerVideo,
                           long avgViewsPerVideo, boolean basedOnCreatorPool) {
    }

    public record CampaignView(UUID id, UUID brandId, String name, CampaignObjective objective, String productType,
                               String productDescription, CampaignStatus status, long targetReach, BigDecimal budgetTotal,
                               String currency, int expectedCreators, LocalDate startDate, LocalDate endDate, String tone,
                               List<String> platforms, List<String> targetCountries, List<String> formats,
                               boolean shipsProduct, Instant activatedAt, Instant createdAt) {
    }

    public record CampaignSummaryView(UUID id, String name, CampaignObjective objective, CampaignStatus status,
                                      BigDecimal budgetTotal, int expectedCreators, Instant createdAt) {
    }

    public record CancelCampaignRequest(@Size(max = 1000) String reason) {
    }

    public record CampaignHistoryView(CampaignStatus from, CampaignStatus to, UUID changedBy, String reason, Instant changedAt) {
    }

    // ------------------------------------------------------------------ brief

    public record BriefDeliverable(@NotBlank @Size(max = 50) String format, @Min(1) int count,
                                   @Min(1) Integer durationSeconds, SocialPlatform platform) {
    }

    /** PUT /ugc/campaigns/{id}/brief : brief rédigé ou corrigé à la main. */
    public record BriefUpdate(@NotBlank @Size(max = 8000) String text, @Size(max = 50) String tone,
                              @Size(max = 4000) String guidelines,
                              @Size(max = 20) List<@Valid @NotNull BriefDeliverable> deliverables) {
    }

    public record BriefView(UUID id, UUID campaignId, String text, String tone, String guidelines,
                            List<Map<String, Object>> deliverables, UgcBriefSource generatedBy, String modelVersion,
                            Instant updatedAt) {
    }

    // ------------------------------------------------------------------ shortlist, offres, créateurs de campagne

    public record ShortlistEntry(UUID creatorId, String displayName, String handle, SocialPlatform platform,
                                 CreatorTier tier, long avgViews, BigDecimal engagementRate, BigDecimal pricePerVideo,
                                 double brandFitScore, long estimatedViews) {
    }

    /** {@code scoredBy} : AI (service IA ou son cache) ou RULES (formule de repli) ; {@code modelVersion} : version du modèle. */
    public record ShortlistView(UUID campaignId, int expectedCreators, List<ShortlistEntry> entries,
                                BigDecimal totalPriceOfTop, String scoredBy, String modelVersion) {
    }

    /** POST /ugc/campaigns/{id}/shortlist/confirm : sans liste, la plateforme retient les meilleurs profils. */
    public record ConfirmShortlistRequest(@Size(max = 150) List<@NotNull UUID> creatorIds) {
    }

    /** POST /ugc/campaigns/{id}/offers : sans liste, toutes les offres non encore envoyées sont mises en file. */
    public record OffersRequest(@Size(max = 150) List<@NotNull UUID> campaignCreatorIds) {
    }

    public record OffersView(int queued, int alreadyQueuedOrSent) {
    }

    public record CampaignCreatorView(UUID id, UUID campaignId, UUID creatorId, String displayName,
                                      CreatorCampaignStatus status, BigDecimal price, long estimatedViews,
                                      double brandFitScore, Instant deliveryDeadline, Instant offerQueuedAt,
                                      Instant offeredAt, Instant offerExpiresAt, Instant respondedAt, UUID replacedById,
                                      ShippingStatus shippingStatus) {
    }

    /** Offre vue par le créateur (GET /ugc/offers) : la campagne, le brief et son prix. */
    public record OfferView(UUID campaignCreatorId, UUID campaignId, String campaignName, String brandName,
                            CampaignObjective objective, String productType, String tone, String briefText,
                            String briefGuidelines, BigDecimal price, CreatorCampaignStatus status, boolean shipsProduct,
                            LocalDate startDate, LocalDate endDate, Instant offeredAt, Instant offerExpiresAt,
                            Instant deliveryDeadline, ShippingStatus shippingStatus) {
    }

    public record CampaignDashboardView(UUID campaignId, CampaignStatus status, int expectedCreators, BigDecimal budgetTotal,
                                        BigDecimal committedAmount, BigDecimal escrowedAmount, BigDecimal releasedAmount,
                                        long targetReach, long estimatedReach, Map<String, Long> creatorsByStatus,
                                        long offersQueued, long offersSent, long contentsToReview,
                                        Map<String, Long> shippingByStatus, int progressPercent) {
    }

    // ------------------------------------------------------------------ paiement

    public record CampaignSplitView(UUID id, UUID campaignCreatorId, UUID creatorId, BigDecimal amount,
                                    BigDecimal platformFee, SplitStatus status, Instant releasedAt) {
    }

    public record CampaignPaymentView(UUID id, UUID campaignId, BigDecimal amount, BigDecimal platformFee, String currency,
                                      PaymentStatus status, Instant paidAt, BigDecimal escrowBalance,
                                      List<CampaignSplitView> splits) {
    }

    // ------------------------------------------------------------------ contenus livrés

    /** POST /ugc/campaign-creators/{id}/deliverables : enregistre un fichier déjà envoyé par URL pré-signée. */
    public record UgcDeliverableRequest(@NotBlank @Size(max = 500) String storageKey, @NotNull DeliverableType type) {
    }

    /** POST /admin/ugc/campaign-creators/{id}/refund : le motif est communiqué au créateur et inscrit dans l'audit. */
    public record RemoveCreatorRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record UgcDeliverableView(UUID id, UUID campaignCreatorId, DeliverableType type, String fileUrl,
                                     MediaType mediaType, long sizeBytes, DeliverableStatus status, int revisionCount,
                                     int maxRevisions, String reviewComment, Instant uploadedAt, Instant reviewedAt,
                                     com.yougc.enums.FileScanStatus scanStatus) {
    }

    // ------------------------------------------------------------------ analytics (M13)

    /** POST /ugc/campaign-creators/{id}/insights : saisie manuelle des performances d'un contenu publié. */
    public record InsightRequest(
            @NotBlank @Size(max = 1000) @Pattern(regexp = "^https?://\\S+$", message = "must be an http(s) URL") String postUrl,
            @NotNull @Min(0) Long views,
            @Min(0) Long likes,
            @Min(0) Long comments,
            @Min(0) Long shares,
            @Min(0) Long saves) {
    }

    public record InsightView(UUID id, UUID campaignCreatorId, String postUrl, long views, long likes, long comments, long shares,
                              long saves, BigDecimal engagementRate, InsightSource source, Instant fetchedAt) {
    }

    /** Une ligne du classement : les créateurs qui ont des chiffres d'abord (rang), les autres à la suite sans rang. */
    public record CreatorInsightRow(Integer rank, UUID campaignCreatorId, UUID creatorId, String displayName,
                                    CreatorCampaignStatus status, BigDecimal price, Long views, Long likes, Long comments,
                                    Long shares, Long saves, BigDecimal engagementRate, BigDecimal cpm, long estimatedViews,
                                    String postUrl, InsightSource source, Instant fetchedAt) {
    }

    /**
     * Indicateurs de campagne. Les coûts ne comptent que les créateurs qui ont des chiffres ({@code reportedSpend}).
     * {@code estimatedMediaValue} = vues ÷ 1000 × CPM de référence ({@code benchmarkCpm}) ; {@code roi} = (valeur − coût) ÷ coût.
     */
    public record CampaignInsightsView(UUID campaignId, String campaignName, int creatorsTotal, int creatorsReporting,
                                       long views, long likes, long comments, long shares, long saves,
                                       BigDecimal engagementRate, BigDecimal reportedSpend, BigDecimal cpm,
                                       BigDecimal benchmarkCpm, BigDecimal estimatedMediaValue, BigDecimal roi,
                                       long targetReach, BigDecimal reachAchievedPercent, List<CreatorInsightRow> ranking) {
    }

    // ------------------------------------------------------------------ logistique

    /**
     * PUT /ugc/campaign-creators/{id}/shipping : le créateur renseigne son adresse ; la marque renseigne le
     * transporteur et le suivi (ce qui marque l'envoi), et peut signaler une livraison ou une perte.
     */
    public record ShippingUpdate(@Size(max = 500) String address, @Size(max = 100) String carrier,
                                 @Size(max = 100) String trackingNumber, ShippingStatus status) {
    }

    /** L'adresse (déchiffrée) n'est visible que du créateur concerné et de la marque de la campagne. */
    public record ShippingView(UUID campaignCreatorId, ShippingStatus status, String address, String carrier,
                               String trackingNumber, Instant shippedAt, Instant receivedAt) {
    }
}
