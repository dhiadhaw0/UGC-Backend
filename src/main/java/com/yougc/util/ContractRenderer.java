package com.yougc.util;

import com.yougc.enums.UsageScope;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Rend le texte d'un contrat depuis son modèle et calcule l'empreinte du contenu signé. Fonctions pures : le même
 * contrat donne toujours le même texte et la même empreinte (c'est ce qui permet de détecter une altération).
 */
public final class ContractRenderer {

    /** Variables acceptées dans un modèle. */
    public static final Set<String> VARIABLES = Set.of("BRAND_NAME", "CREATOR_NAME", "BOOKING_TITLE", "USAGE_SCOPES",
            "TERRITORY", "USAGE_DURATION", "EXCLUSIVITY", "FEE", "DATE");

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Z_]+)}}");

    private ContractRenderer() {
    }

    /** Ce qu'un contrat dit, hors texte du modèle. */
    public record Terms(String language, String brandName, String creatorName, String bookingTitle, Set<UsageScope> scopes,
                        List<String> territoryCodes, boolean perpetual, Integer usageMonths, int exclusivityMonths,
                        String exclusivityNote, BigDecimal fee, String currency, LocalDate date) {
    }

    /** Variables d'un modèle qui ne sont pas connues (à refuser à l'enregistrement du modèle). */
    public static List<String> unknownVariables(String template) {
        List<String> unknown = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(template);
        while (m.find()) {
            if (!VARIABLES.contains(m.group(1)) && !unknown.contains(m.group(1))) {
                unknown.add(m.group(1));
            }
        }
        return unknown;
    }

    public static String render(String template, Terms t) {
        boolean fr = !"en".equals(t.language());
        Map<String, String> values = Map.of(
                "BRAND_NAME", t.brandName(),
                "CREATOR_NAME", t.creatorName(),
                "BOOKING_TITLE", t.bookingTitle(),
                "USAGE_SCOPES", scopes(t.scopes(), fr),
                "TERRITORY", territory(t.territoryCodes(), fr),
                "USAGE_DURATION", duration(t.perpetual(), t.usageMonths(), fr),
                "EXCLUSIVITY", exclusivity(t.exclusivityMonths(), t.exclusivityNote(), fr),
                "FEE", amount(t.fee(), t.currency()),
                "DATE", t.date().toString());
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? m.group() : value));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String scopes(Set<UsageScope> scopes, boolean fr) {
        return new TreeSet<>(scopes).stream().map(s -> label(s, fr)).collect(Collectors.joining(", "));
    }

    private static String label(UsageScope s, boolean fr) {
        return switch (s) {
            case SOCIAL -> fr ? "réseaux sociaux" : "social media";
            case WEBSITE -> fr ? "site web" : "website";
            case PAID_ADS -> fr ? "publicité payante en ligne" : "paid online advertising";
            case PRINT -> fr ? "supports imprimés" : "print";
            case TV -> fr ? "télévision et cinéma" : "TV and cinema";
            case EMAIL -> fr ? "e-mailing" : "email marketing";
            case IN_STORE -> fr ? "points de vente" : "in-store";
        };
    }

    static String territory(List<String> codes, boolean fr) {
        if (codes == null || codes.isEmpty()) {
            return fr ? "Le droit d'utilisation est consenti pour le monde entier."
                    : "The right of use is granted worldwide.";
        }
        String list = String.join(", ", codes);
        return fr ? "Le droit d'utilisation est limité aux pays suivants : " + list + "."
                : "The right of use is limited to the following countries: " + list + ".";
    }

    static String duration(boolean perpetual, Integer months, boolean fr) {
        if (perpetual || months == null) {
            return fr ? "Le droit d'utilisation est consenti sans limite de durée."
                    : "The right of use is granted without time limit.";
        }
        return fr ? "Le droit d'utilisation est consenti pour une durée de " + months + " mois à compter de la date du présent contrat."
                : "The right of use is granted for " + months + " months from the date of this agreement.";
    }

    static String exclusivity(int months, String note, boolean fr) {
        String extra = note == null || note.isBlank() ? "" : " " + note.trim();
        if (months <= 0) {
            return fr ? "Aucune exclusivité n'est consentie : le Créateur reste libre de proposer des contenus similaires à d'autres marques."
                    : "No exclusivity is granted: the Creator remains free to offer similar content to other brands.";
        }
        return fr ? "Le Créateur s'interdit de réaliser des contenus pour des marques concurrentes pendant " + months + " mois." + extra
                : "The Creator shall not produce content for competing brands for " + months + " months." + extra;
    }

    /** « 800.000 TND » : le montant garde les décimales de sa devise (jamais d'arrondi). */
    public static String amount(BigDecimal fee, String currency) {
        return fee.setScale(Currencies.decimals(currency), java.math.RoundingMode.UNNECESSARY).toPlainString() + " " + currency;
    }

    /** Forme canonique de tout ce qui fait le contrat (texte compris) : c'est elle qui est signée. */
    public static String canonical(String bookingId, String creatorId, int version, Set<UsageScope> scopes,
                                   List<String> territoryCodes, boolean perpetual, Integer usageMonths,
                                   int exclusivityMonths, String exclusivityNote, BigDecimal fee, String currency,
                                   String title, String body) {
        return String.join("|", "v1", bookingId, creatorId, String.valueOf(version),
                new TreeSet<>(scopes).toString(), territoryCodes == null ? "" : String.join(",", territoryCodes),
                String.valueOf(perpetual), String.valueOf(usageMonths), String.valueOf(exclusivityMonths),
                exclusivityNote == null ? "" : exclusivityNote, fee.toPlainString(), currency, title, body);
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
