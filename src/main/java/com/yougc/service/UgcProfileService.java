package com.yougc.service;

import com.yougc.dto.UgcDtos.UgcProfileUpdate;
import com.yougc.dto.UgcDtos.UgcProfileView;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.enums.CreatorTier;
import com.yougc.exception.ApiException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.UgcCreatorProfileRepository;
import com.yougc.util.Currencies;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Profil UGC d'un créateur (M12) : réseau, audience, tarif, catégories et étiquettes. Le tier (NANO à CELEB) est déduit
 * des vues moyennes ; les scores de performance et de fiabilité appartiennent à la plateforme ({@link UgcScoreService}).
 */
@Service
public class UgcProfileService {

    private final UgcCreatorProfileRepository profiles;
    private final CreatorRepository creators;
    private final CreatorTaxonomyService taxonomy;
    private final Clock clock;

    public UgcProfileService(UgcCreatorProfileRepository profiles, CreatorRepository creators,
                             CreatorTaxonomyService taxonomy, Clock clock) {
        this.profiles = profiles;
        this.creators = creators;
        this.taxonomy = taxonomy;
        this.clock = clock;
    }

    /** NANO < 10 k vues, MICRO < 100 k, MID < 500 k, MACRO < 1 M, CELEB au-delà. */
    public static CreatorTier tierOf(long avgViews) {
        if (avgViews < 10_000) {
            return CreatorTier.NANO;
        }
        if (avgViews < 100_000) {
            return CreatorTier.MICRO;
        }
        if (avgViews < 500_000) {
            return CreatorTier.MID;
        }
        return avgViews < 1_000_000 ? CreatorTier.MACRO : CreatorTier.CELEB;
    }

    @Transactional(readOnly = true)
    public UgcProfileView get(UUID userId) {
        Creator creator = creatorOf(userId);
        UgcCreatorProfile profile = profiles.findByCreatorId(creator.getId())
                .orElseThrow(() -> new ResourceNotFoundException("UGC profile of creator", creator.getId()));
        return view(profile);
    }

    @Transactional
    public UgcProfileView upsert(UUID userId, UgcProfileUpdate cmd) {
        Creator creator = creatorOf(userId);
        requireShares("audienceGeo", cmd.audienceGeo());
        requireShares("audienceAge", cmd.audienceAge());
        requireShares("audienceGender", cmd.audienceGender());
        UgcCreatorProfile profile = profiles.findByCreatorId(creator.getId()).orElseGet(() -> new UgcCreatorProfile(creator.getId()));
        CreatorTier tier = tierOf(cmd.avgViews());
        profile.update(cmd.handle().trim(), cmd.platform(), tier, cmd.avgViews(), cmd.engagementRate(),
                cmd.postingFrequency() == null ? BigDecimal.ZERO : cmd.postingFrequency(),
                copy(cmd.audienceGeo()), copy(cmd.audienceAge()), copy(cmd.audienceGender()), Currencies.checkedAmount(cmd.pricePerVideo(), Currencies.PLATFORM),
                Boolean.TRUE.equals(cmd.acceptsGifted()), cmd.acceptsPaid() == null || cmd.acceptsPaid(), clock.instant());
        profile = profiles.saveAndFlush(profile);
        creator.applyTier(tier);
        if (cmd.categoryIds() != null) {
            taxonomy.replaceCategories(creator.getId(), cmd.categoryIds());
        }
        if (cmd.tagIds() != null) {
            taxonomy.replaceTags(creator.getId(), cmd.tagIds());
        }
        return view(profile);
    }

    private UgcProfileView view(UgcCreatorProfile p) {
        return new UgcProfileView(p.getId(), p.getCreatorId(), p.getHandle(), p.getPlatform(), p.getTier(), p.getAvgViews(),
                p.getEngagementRate(), p.getPostingFrequency(), p.getAudienceGeo(), p.getAudienceAge(), p.getAudienceGender(),
                p.getPerformanceScore(), p.getReliabilityScore(), p.getAcceptanceRate(), p.getDeliveryTimeDays(),
                p.getPricePerVideo(), p.isAcceptsGifted(), p.isAcceptsPaid(), taxonomy.categoriesOf(p.getCreatorId()),
                taxonomy.tagsOf(p.getCreatorId()));
    }

    private Creator creatorOf(UUID userId) {
        return creators.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("creator profile of user", userId));
    }

    private static Map<String, Double> copy(Map<String, Double> source) {
        return source == null ? new HashMap<>() : new HashMap<>(source);
    }

    /** Une répartition d'audience (pays, âges, genres) : parts entre 0 et 1 dont la somme ne dépasse pas 1. */
    private static void requireShares(String field, Map<String, Double> shares) {
        if (shares == null || shares.isEmpty()) {
            return;
        }
        double sum = shares.values().stream().mapToDouble(v -> v == null ? 0 : v).sum();
        if (sum > 1.0001) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_AUDIENCE",
                    field + " shares must add up to at most 1 (got " + sum + ")");
        }
    }

    /** Pour les tests et les listes : profils de plusieurs créateurs. */
    @Transactional(readOnly = true)
    public List<UgcCreatorProfile> profilesOf(java.util.Collection<UUID> creatorIds) {
        return profiles.findByCreatorIdIn(creatorIds);
    }
}
