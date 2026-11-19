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
}
