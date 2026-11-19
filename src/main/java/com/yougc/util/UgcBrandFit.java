package com.yougc.util;

import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.util.BrandFitFormula.Components;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Brand Fit d'un créateur pour une campagne UGC : le plan B en Java de ce que fait le service IA. Mêmes composantes,
 * mêmes bornes, même arrondi que {@code ai-service/app/scoring.py} : un test de contrat le vérifie sur un exemple commun.
 * <ul>
 *   <li>C = catégorie du créateur = produit de la campagne (1, sinon 0,3 ; neutre sans catégorie) ;</li>
 *   <li>S = ton de la campagne parmi ses étiquettes (1, sinon 0,2 ; neutre sans donnée) ;</li>
 *   <li>A = part de son audience dans les pays visés (neutre sans donnée) ;</li>
 *   <li>P = moitié score de performance, moitié engagement (10 % = excellent) ;</li>
 *   <li>R = fiabilité ; H = nombre d'avis (10 = historique complet).</li>
 * </ul>
 */
public final class UgcBrandFit {

    public static final String FORMULA_VERSION = "formula-v1";
    /** Taux d'engagement jugé excellent (10 %) : au-delà, la composante vaut 1. */
    public static final double ENGAGEMENT_EXCELLENT = 0.10;
    private static final int HISTORY_SATURATION = 10;

    private UgcBrandFit() {
    }

    public static BrandFitFormula.Result score(ScoreContext context, CreatorFeatures c) {
        Set<String> categories = normalized(c.categories());
        Set<String> tones = normalized(c.toneTags());
        String wantedCategory = lower(context.category());
        String wantedTone = lower(context.tone());

        double category = categories.isEmpty() ? BrandFitFormula.NEUTRAL : categories.contains(wantedCategory) ? 1.0 : 0.3;
        double style = wantedTone.isEmpty() || tones.isEmpty() ? BrandFitFormula.NEUTRAL : tones.contains(wantedTone) ? 1.0 : 0.2;
        double audience = BrandFitFormula.NEUTRAL;
        if (context.countries() != null && !context.countries().isEmpty() && c.audienceGeo() != null && !c.audienceGeo().isEmpty()) {
            audience = Math.min(1.0, context.countries().stream().mapToDouble(k -> c.audienceGeo().getOrDefault(k, 0.0)).sum());
        }
        double performance = 0.5 * clamp01(c.performanceScore() / 100.0) + 0.5 * clamp01(c.engagementRate() / ENGAGEMENT_EXCELLENT);
        double reliability = clamp01(c.reliabilityScore() / 100.0);
        double history = Math.min(1.0, c.ratingCount() / (double) HISTORY_SATURATION);
        return BrandFitFormula.compute(new Components(category, style, audience, performance, reliability, history));
    }

    private static Set<String> normalized(java.util.Collection<String> values) {
        Set<String> out = new HashSet<>();
        if (values != null) {
            values.forEach(v -> out.add(lower(v)));
        }
        return out;
    }

    private static String lower(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }

    static double clamp01(double v) {
        return Math.min(1.0, Math.max(0.0, v));
    }
}
