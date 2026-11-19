package com.yougc.util;

import java.util.Collection;
import java.util.Locale;

/**
 * Prévision de vues : formule d'abord, régression quand l'historique suffira. Même formule que
 * {@code ai-service/app/views.py} (vérifiée par un test de contrat) :
 * <pre>VuesPrédites = VuesMoy × MultCatégorie × Tendance × IndiceFiabilité</pre>
 * MultCatégorie : 1,1 si une catégorie du créateur correspond au produit, 0,9 sinon, 1,0 sans catégorie.
 * Tendance : 1,0 tant qu'aucun historique de vues n'existe. IndiceFiabilité : fiabilité ÷ 100, bornée à [0,5 ; 1].
 * Intervalle : ± 25 %.
 */
public final class ViewsPredictor {

    public static final String VERSION = "views-formula-v1";
    private static final double CATEGORY_MATCH = 1.1;
    private static final double CATEGORY_MISMATCH = 0.9;
    private static final double TREND = 1.0;
    private static final double INTERVAL = 0.25;

    private ViewsPredictor() {
    }

    public record Prediction(long views, long low, long high) {
    }

    /** @param categories noms de catégories du créateur (la casse et les espaces sont ignorés) */
    public static Prediction predict(String productCategory, Collection<String> categories, double reliabilityScore, long avgViews) {
        String wanted = productCategory == null ? "" : productCategory.trim().toLowerCase(Locale.ROOT);
        boolean known = categories != null && !categories.isEmpty();
        double categoryMultiplier = !known ? 1.0
                : categories.stream().anyMatch(c -> c.trim().toLowerCase(Locale.ROOT).equals(wanted)) ? CATEGORY_MATCH : CATEGORY_MISMATCH;
        double reliabilityIndex = Math.min(1.0, Math.max(0.5, reliabilityScore / 100.0));
        double views = avgViews * categoryMultiplier * TREND * reliabilityIndex;
        return new Prediction(Math.round(views), Math.round(views * (1 - INTERVAL)), Math.round(views * (1 + INTERVAL)));
    }
}
