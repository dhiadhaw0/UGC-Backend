package com.yougc.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Devises acceptées par la plateforme et leur précision (norme ISO 4217).
 *
 * <p>Le dinar tunisien se divise en 1000 millimes : <b>3 décimales</b>. L'euro en a 2. Un montant n'est jamais arrondi
 * en silence : {@link #require} refuse un montant plus précis que sa devise.
 */
public final class Currencies {

    /** Devises que la plateforme sait afficher, calculer et stocker (ajouter ici = ajouter aux textes et aux tarifs). */
    public static final Set<String> SUPPORTED = Set.of("TND", "EUR");

    /**
     * Devise de tous les nouveaux enregistrements (réservations, offres, missions, devis…). Un seul point de bascule :
     * passer à {@code "TND"} suppose aussi un moyen d'encaisser en dinars (voir docs/RESTE_A_FAIRE.md, « Paiement en
     * Tunisie ») et la migration qui change le défaut des colonnes {@code currency}.
     */
    public static final String PLATFORM = "EUR";

    private static final Map<String, Integer> DECIMALS = Map.of("TND", 3, "EUR", 2);

    private Currencies() {
    }

    /** `tnd` → `TND` ; {@code null} reste {@code null}. */
    public static String normalize(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isSupported(String code) {
        return code != null && SUPPORTED.contains(normalize(code));
    }

    /** Nombre de décimales de la devise (2 si inconnue : jamais plus permissif que l'euro). */
    public static int decimals(String code) {
        Integer d = code == null ? null : DECIMALS.get(normalize(code));
        return d == null ? 2 : d;
    }

    /** Décimales de la devise de la plateforme (montants sans devise propre : tarifs par défaut, totaux d'admin). */
    public static int platformDecimals() {
        return decimals(PLATFORM);
    }

    /** Plus petite unité (1 millime, 1 centime) sous forme de montant : 0.001 ou 0.01. */
    public static BigDecimal minorUnit(String code) {
        return BigDecimal.valueOf(1, decimals(code));
    }

    /** Montant à l'échelle de la devise ; lève {@link ArithmeticException} s'il faudrait arrondir. */
    public static BigDecimal require(BigDecimal amount, String code) {
        return amount.setScale(decimals(code), RoundingMode.UNNECESSARY);
    }

    /** Résultat d'un calcul (commission, part) arrondi à la plus petite unité de la devise. */
    public static BigDecimal round(BigDecimal amount, String code, RoundingMode mode) {
        return amount.setScale(decimals(code), mode);
    }

    /**
     * Devise saisie par l'utilisateur : absente = devise de la plateforme ; inconnue = 422 {@code CURRENCY_NOT_SUPPORTED}.
     */
    public static String requestedOrPlatform(String code) {
        if (code == null || code.isBlank()) {
            return PLATFORM;
        }
        String normalized = normalize(code);
        if (!SUPPORTED.contains(normalized)) {
            throw new com.yougc.exception.BusinessRuleException("CURRENCY_NOT_SUPPORTED",
                    "Currency " + normalized + " is not supported (supported: " + String.join(", ", SUPPORTED.stream().sorted().toList()) + ")");
        }
        return normalized;
    }

    /** Montant saisi : refuse (422 {@code AMOUNT_PRECISION_INVALID}) toute décimale que la devise ne possède pas. */
    public static BigDecimal checkedAmount(BigDecimal amount, String code) {
        if (amount == null) {
            return null;
        }
        if (!fits(amount, code)) {
            throw new com.yougc.exception.BusinessRuleException("AMOUNT_PRECISION_INVALID",
                    "Amount " + amount.toPlainString() + " has more than " + decimals(code) + " decimals for " + normalize(code));
        }
        return amount.setScale(decimals(code), RoundingMode.UNNECESSARY);
    }

    /** Vrai si le montant n'a pas plus de décimales que la devise ne le permet. */
    public static boolean fits(BigDecimal amount, String code) {
        return amount.stripTrailingZeros().scale() <= decimals(code);
    }
}
