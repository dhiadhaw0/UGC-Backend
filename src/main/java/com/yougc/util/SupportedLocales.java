package com.yougc.util;

import java.util.Locale;
import java.util.Set;

/** Langues des e-mails et des notifications : français (défaut), anglais et arabe. */
public final class SupportedLocales {

    public static final String FR = "fr";
    public static final String EN = "en";
    public static final String AR = "ar";

    /** Expression de validation Bean Validation (doit rester une constante de compilation). */
    public static final String PATTERN = "^(fr|en|ar)$";
    public static final String PATTERN_MESSAGE = "must be fr, en or ar";

    private static final Set<String> SUPPORTED = Set.of(FR, EN, AR);

    private SupportedLocales() {
    }

    /** Langue prise en charge pour une valeur quelconque ; toute autre valeur, ou null : français. */
    public static String of(String locale) {
        if (locale == null) {
            return FR;
        }
        String normalized = locale.trim().toLowerCase(Locale.ROOT);
        return SUPPORTED.contains(normalized) ? normalized : FR;
    }
}
