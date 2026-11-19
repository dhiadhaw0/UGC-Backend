package com.yougc.util;

/**
 * Formule Brand Fit à poids fixes du cahier des charges (spec section 9) :
 * <pre>BrandFit = 0.35·C + 0.25·S + 0.15·A + 0.15·P + 0.05·R + 0.05·H</pre>
 * C = catégorie, S = style, A = audience, P = performance, R = fiabilité, H = historique (chacun dans [0, 1]).
 * C'est le « plan B » codé en Java : le modèle appris (service IA) la remplace en production.
 */
public final class BrandFitFormula {

    public static final double W_CATEGORY = 0.35;
    public static final double W_STYLE = 0.25;
    public static final double W_AUDIENCE = 0.15;
    public static final double W_PERFORMANCE = 0.15;
    public static final double W_RELIABILITY = 0.05;
    public static final double W_HISTORY = 0.05;

    /** Valeur neutre quand l'information n'existe pas encore. */
    public static final double NEUTRAL = 0.5;

    private BrandFitFormula() {
    }

    public record Components(double category, double style, double audience, double performance,
                             double reliability, double history) {
        public Components {
            check("category", category);
            check("style", style);
            check("audience", audience);
            check("performance", performance);
            check("reliability", reliability);
            check("history", history);
        }

        private static void check(String name, double v) {
            if (Double.isNaN(v) || v < 0.0 || v > 1.0) {
                throw new IllegalArgumentException(name + " must be within [0, 1], got " + v);
            }
        }
    }

    public record Result(double score, Components components) {
    }

    public static Result compute(Components c) {
        double raw = W_CATEGORY * c.category() + W_STYLE * c.style() + W_AUDIENCE * c.audience()
                + W_PERFORMANCE * c.performance() + W_RELIABILITY * c.reliability() + W_HISTORY * c.history();
        double rounded = Math.round(raw * 10_000d) / 10_000d;
        return new Result(Math.min(1.0, Math.max(0.0, rounded)), c);
    }

    /** Fiabilité = 100 − 10 × retards − 5 × refus (plancher 0), normalisée dans [0, 1]. */
    public static double reliability(int lateDeliveries, int declines) {
        if (lateDeliveries < 0 || declines < 0) {
            throw new IllegalArgumentException("counts must not be negative");
        }
        double index = 100.0 - 10.0 * lateDeliveries - 5.0 * declines;
        return Math.max(0.0, index) / 100.0;
    }
}
