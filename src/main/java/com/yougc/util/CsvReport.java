package com.yougc.util;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Écriture CSV (RFC 4180) sûre pour Excel et Google Sheets : un champ saisi par un utilisateur (nom, URL) qui commence
 * par {@code = + - @} ou une tabulation serait exécuté comme une formule à l'ouverture du fichier (injection CSV) ;
 * il est donc précédé d'une apostrophe (toutes les cellules sont traitées : les nombres du rapport ne sont jamais négatifs).
 */
public final class CsvReport {

    private static final String SEPARATOR = ",";

    private final StringBuilder out = new StringBuilder();

    public CsvReport row(List<String> cells) {
        out.append(cells.stream().map(CsvReport::escape).collect(Collectors.joining(SEPARATOR))).append("\r\n");
        return this;
    }

    public byte[] bytes() {
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Un texte saisi par un utilisateur : neutralisé contre les formules, puis protégé par des guillemets si besoin. */
    public static String escape(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.contains(SEPARATOR) || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    /** Représentation texte d'une valeur calculée (vide si absente). */
    public static String number(Object value) {
        return value == null ? "" : value.toString();
    }
}
