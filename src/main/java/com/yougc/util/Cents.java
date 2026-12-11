package com.yougc.util;

import java.math.BigDecimal;

/** Conversion montant ↔ plus petite unité monétaire (centimes) : exacte, jamais de double. */
public final class Cents {

    private Cents() {
    }

    /** 12,34 € → 1234. Lève une exception si le montant a plus de 2 décimales (pas d'arrondi silencieux). */
    public static long of(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    public static BigDecimal toAmount(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }

    /**
     * Montant → plus petite unité <b>de sa devise</b> (Stripe : centimes pour l'EUR, millimes pour le TND).
     * Lève une exception s'il y a plus de décimales que la devise n'en a : pas d'arrondi silencieux.
     */
    public static long of(BigDecimal amount, String currency) {
        return amount.movePointRight(Currencies.decimals(currency)).longValueExact();
    }

    /** Plus petite unité d'une devise → montant ({@code toAmount(1234, "TND")} = 1.234). */
    public static BigDecimal toAmount(long minorUnits, String currency) {
        return BigDecimal.valueOf(minorUnits, Currencies.decimals(currency));
    }
}
