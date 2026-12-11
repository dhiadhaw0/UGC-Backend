package com.yougc.util;

/**
 * Règle de validation des numéros de téléphone : tout numéro international reste accepté (chiffres, espaces,
 * « + », parenthèses, points, tirets), mais un numéro tunisien ({@code +216} ou {@code 00216}) doit comporter
 * exactement 8 chiffres derrière l'indicatif.
 */
public final class PhoneRules {

    public static final String REGEX =
            "^((?!(\\+|00)216)[+0-9 ().-]*|(\\+|00)216(?=(?:[ .-]*[0-9]){8}$)[ .0-9-]*)$";
    public static final String MESSAGE = "must be a valid phone number (Tunisia: +216 followed by 8 digits)";

    private PhoneRules() {
    }
}
