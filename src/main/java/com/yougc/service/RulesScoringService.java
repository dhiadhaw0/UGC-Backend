package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.enums.CreativeRole;
import com.yougc.util.BrandFitFormula;
import com.yougc.util.BrandFitFormula.Components;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Scoring par règles (phase 3). Les composantes qui dépendent de données encore absentes
 * (style, audience : profils UGC en phase 7 ; retards et refus : historique de livraisons) valent la valeur
 * neutre ou celle de la formule sans incident.
 */
@Service
public class RulesScoringService implements ScoringService, UgcScoringService {

    private static final double SECONDARY_ROLE_FIT = 0.7;
    private static final double MAX_RATING = 5.0;
    private static final int HISTORY_SATURATION = 10;
    /** Taux d'engagement jugé excellent (10 %) : au-delà, la composante vaut 1. */
    private static final double ENGAGEMENT_EXCELLENT = 0.10;

    @Override
    public BrandFitFormula.Result score(Brief brief, Creator creator, CreativeRole role) {
        double category = creator.getPrimaryRole() == role ? 1.0
                : creator.getSecondaryRoles().contains(role) ? SECONDARY_ROLE_FIT : 0.0;
        double performance = creator.getRatingCount() > 0 ? ratio(creator.getRatingAvg(), MAX_RATING) : BrandFitFormula.NEUTRAL;
        double history = Math.min(1.0, creator.getRatingCount() / (double) HISTORY_SATURATION);
        return BrandFitFormula.compute(new Components(category, BrandFitFormula.NEUTRAL, BrandFitFormula.NEUTRAL,
                performance, BrandFitFormula.reliability(0, 0), history));
    }

    /**
     * Campagne UGC : C = catégorie du créateur = type de produit ; S = ton de la campagne parmi ses étiquettes ;
     * A = part de son audience dans les pays visés ; P = performance (score plateforme et engagement) ;
     * R = fiabilité ; H = nombre d'avis. Une donnée absente vaut la valeur neutre.
     */
    @Override
    public BrandFitFormula.Result score(UgcCampaign campaign, Creator creator, UgcCreatorProfile profile,
                                        Set<String> categories, Set<String> toneTags) {
        double category = categories.isEmpty() ? BrandFitFormula.NEUTRAL
                : categories.contains(campaign.getProductType().trim().toLowerCase()) ? 1.0 : 0.3;
        String tone = campaign.getTone() == null ? "" : campaign.getTone().trim().toLowerCase();
        double style = tone.isEmpty() || toneTags.isEmpty() ? BrandFitFormula.NEUTRAL : toneTags.contains(tone) ? 1.0 : 0.2;
        double audience = BrandFitFormula.NEUTRAL;
        if (!campaign.getTargetCountries().isEmpty() && !profile.getAudienceGeo().isEmpty()) {
            audience = Math.min(1.0, campaign.getTargetCountries().stream()
                    .mapToDouble(c -> profile.getAudienceGeo().getOrDefault(c, 0.0)).sum());
        }
        double performance = 0.5 * clamp01(profile.getPerformanceScore().doubleValue() / 100.0)
                + 0.5 * clamp01(profile.getEngagementRate().doubleValue() / ENGAGEMENT_EXCELLENT);
        double reliability = clamp01(profile.getReliabilityScore().doubleValue() / 100.0);
        double history = Math.min(1.0, creator.getRatingCount() / (double) HISTORY_SATURATION);
        return BrandFitFormula.compute(new Components(category, style, audience, performance, reliability, history));
    }

    private static double clamp01(double v) {
        return Math.min(1.0, Math.max(0.0, v));
    }

    private static double ratio(BigDecimal value, double max) {
        return Math.min(1.0, Math.max(0.0, value.doubleValue() / max));
    }
}
