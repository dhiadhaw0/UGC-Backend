package com.yougc.util;

import java.util.Locale;

/** Motifs LIKE sûrs pour la recherche texte (les caractères génériques saisis par l'utilisateur sont neutralisés). */
public final class SearchPatterns {

    /** Caractère d'échappement à passer à {@code cb.like(expression, pattern, ESCAPE)}. */
    public static final char ESCAPE = '\\';

    private SearchPatterns() {
    }

    /** {@code %texte%} en minuscules, ou {@code null} si le texte est vide. */
    public static String contains(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String escaped = text.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
