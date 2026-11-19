package com.yougc.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Vérification de la signature des webhooks Stripe : en-tête {@code Stripe-Signature: t=<ts>,v1=<hmac>[,v1=...]}
 * où {@code hmac = HMAC-SHA256(secret, "<ts>.<corps brut>")}. Comparaison en temps constant, tolérance sur l'horodatage
 * (anti-rejeu).
 */
public final class StripeSignature {

    private StripeSignature() {
    }

    public enum Result {
        VALID, MALFORMED_HEADER, TIMESTAMP_OUT_OF_TOLERANCE, MISMATCH
    }

    public static Result verify(String payload, String header, String secret, Instant now, Duration tolerance) {
        if (payload == null || header == null || header.isBlank() || secret == null || secret.isBlank()) {
            return Result.MALFORMED_HEADER;
        }
        Long timestamp = null;
        List<String> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if (kv[0].equals("t")) {
                try {
                    timestamp = Long.parseLong(kv[1]);
                } catch (NumberFormatException e) {
                    return Result.MALFORMED_HEADER;
                }
            } else if (kv[0].equals("v1")) {
                signatures.add(kv[1]);
            }
        }
        if (timestamp == null || signatures.isEmpty()) {
            return Result.MALFORMED_HEADER;
        }
        // La signature est vérifiée AVANT la tolérance : on ne révèle rien sur la validité à un attaquant sans la clé.
        byte[] expected = hmac(secret, timestamp + "." + payload).getBytes(StandardCharsets.UTF_8);
        boolean match = false;
        for (String candidate : signatures) {
            match |= MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.UTF_8));
        }
        if (!match) {
            return Result.MISMATCH;
        }
        long skew = Math.abs(now.getEpochSecond() - timestamp);
        return skew > tolerance.toSeconds() ? Result.TIMESTAMP_OUT_OF_TOLERANCE : Result.VALID;
    }

    /** Pour les tests et les outils : calcule l'en-tête valide d'un corps donné. */
    public static String header(String payload, String secret, long timestamp) {
        return "t=" + timestamp + ",v1=" + hmac(secret, timestamp + "." + payload);
    }

    private static String hmac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 not available", e);
        }
    }
}
