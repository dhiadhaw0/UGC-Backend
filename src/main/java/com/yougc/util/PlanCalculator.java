package com.yougc.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Calcul de l'assistant de campagne : à partir d'au moins une des trois grandeurs (nombre de créateurs, budget,
 * reach cible) et des moyennes du vivier (prix et vues d'une vidéo), complète les deux autres.
 * <ul>
 *   <li>nombre de créateurs connu : budget = n × prix moyen ; reach = n × vues moyennes ;</li>
 *   <li>budget connu : n = budget ÷ prix moyen (arrondi inférieur) ;</li>
 *   <li>reach connu : n = reach ÷ vues moyennes (arrondi supérieur).</li>
 * </ul>
 * Une grandeur fournie par la marque n'est jamais écrasée. Les bornes (3 à 120 créateurs) sont vérifiées par l'appelant.
 */
public final class PlanCalculator {

    private PlanCalculator() {
    }

    public record Plan(int expectedCreators, BigDecimal budgetTotal, long estimatedReach) {
    }

    /**
     * @param reach     reach cible (peut être null)
     * @param budget    budget total (peut être null)
     * @param creators  nombre de créateurs (peut être null)
     * @param avgPrice  prix moyen d'une vidéo, strictement positif
     * @param avgViews  vues moyennes d'une vidéo, strictement positives
     */
    public static Plan compute(Long reach, BigDecimal budget, Integer creators, BigDecimal avgPrice, long avgViews) {
        if (reach == null && budget == null && creators == null) {
            throw new IllegalArgumentException("Provide at least one of: number of creators, budget, target reach");
        }
        if (avgPrice.signum() <= 0 || avgViews <= 0) {
            throw new IllegalArgumentException("Averages must be positive");
        }
        int n;
        if (creators != null) {
            n = creators;
        } else if (budget != null) {
            n = clamp(budget.divide(avgPrice, 0, RoundingMode.FLOOR));
        } else {
            n = clamp(BigDecimal.valueOf(reach).divide(BigDecimal.valueOf(avgViews), 0, RoundingMode.CEILING));
        }
        BigDecimal totalBudget = budget != null ? budget : avgPrice.multiply(BigDecimal.valueOf(n)).setScale(Currencies.platformDecimals(), RoundingMode.HALF_UP);
        long totalReach = reach != null ? reach : Math.multiplyExact(avgViews, (long) n);
        return new Plan(n, totalBudget, totalReach);
    }

    /** Un nombre de créateurs absurde (budget démesuré) est ramené à une borne que l'appelant rejettera. */
    private static int clamp(BigDecimal value) {
        return value.min(BigDecimal.valueOf(1_000_000)).intValue();
    }

    /** Reach estimé d'un groupe de créateurs à partir de leurs vues moyennes. */
    public static long estimateReach(long avgViewsPerCreator, int creators) {
        return Math.multiplyExact(avgViewsPerCreator, (long) creators);
    }
}
