package com.yougc.util;

import com.yougc.util.StripeSignature.Result;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StripeSignatureTest {

    private static final String SECRET = "whsec_abc123";
    private static final String PAYLOAD = "{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\"}";
    private static final Instant NOW = Instant.parse("2026-11-19T12:00:00Z");
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private String header(long timestamp) {
        return StripeSignature.header(PAYLOAD, SECRET, timestamp);
    }

    @Test
    void aFreshCorrectlySignedPayloadIsValid() {
        assertThat(StripeSignature.verify(PAYLOAD, header(NOW.getEpochSecond()), SECRET, NOW, TOLERANCE)).isEqualTo(Result.VALID);
    }

    @Test
    void theSignatureMatchesTheDocumentedStripeAlgorithm() {
        // HMAC-SHA256 de "<t>.<corps>" avec le secret, en hexadécimal minuscule
        String header = StripeSignature.header("{}", "secret", 1700000000L);

        assertThat(header).startsWith("t=1700000000,v1=").matches("t=\\d+,v1=[0-9a-f]{64}");
        assertThat(header).isEqualTo(StripeSignature.header("{}", "secret", 1700000000L)); // déterministe
        assertThat(header).isNotEqualTo(StripeSignature.header("{}", "other", 1700000000L));
    }

    @Test
    void aTamperedBodyOrSecretIsRejected() {
        String good = header(NOW.getEpochSecond());

        assertThat(StripeSignature.verify(PAYLOAD + " ", good, SECRET, NOW, TOLERANCE)).isEqualTo(Result.MISMATCH);
        assertThat(StripeSignature.verify(PAYLOAD, good, "whsec_other", NOW, TOLERANCE)).isEqualTo(Result.MISMATCH);
    }

    @Test
    void theTimestampIsPartOfTheSignedData() {
        // on ne peut pas rejouer une vieille signature en changeant simplement t=
        String old = header(NOW.getEpochSecond() - 3600);
        String forged = old.replace("t=" + (NOW.getEpochSecond() - 3600), "t=" + NOW.getEpochSecond());

        assertThat(StripeSignature.verify(PAYLOAD, forged, SECRET, NOW, TOLERANCE)).isEqualTo(Result.MISMATCH);
    }

    @Test
    void oldAndFutureTimestampsAreOutsideTheTolerance() {
        assertThat(StripeSignature.verify(PAYLOAD, header(NOW.getEpochSecond() - 301), SECRET, NOW, TOLERANCE))
                .isEqualTo(Result.TIMESTAMP_OUT_OF_TOLERANCE);
        assertThat(StripeSignature.verify(PAYLOAD, header(NOW.getEpochSecond() + 301), SECRET, NOW, TOLERANCE))
                .isEqualTo(Result.TIMESTAMP_OUT_OF_TOLERANCE);
        assertThat(StripeSignature.verify(PAYLOAD, header(NOW.getEpochSecond() - 300), SECRET, NOW, TOLERANCE)).isEqualTo(Result.VALID);
    }

    @Test
    void severalV1SignaturesAreAcceptedIfOneMatches() {
        long t = NOW.getEpochSecond();
        String valid = header(t);
        String multi = valid + ",v1=" + "0".repeat(64);
        String multiReversed = "t=" + t + ",v1=" + "0".repeat(64) + "," + valid.substring(valid.indexOf("v1="));

        assertThat(StripeSignature.verify(PAYLOAD, multi, SECRET, NOW, TOLERANCE)).isEqualTo(Result.VALID);
        assertThat(StripeSignature.verify(PAYLOAD, multiReversed, SECRET, NOW, TOLERANCE)).isEqualTo(Result.VALID);
    }

    @Test
    void malformedHeadersAreRejected() {
        for (String bad : new String[]{"", " ", "garbage", "t=abc,v1=00", "v1=" + "0".repeat(64), "t=123", "t=,v1="}) {
            assertThat(StripeSignature.verify(PAYLOAD, bad, SECRET, NOW, TOLERANCE)).as(bad).isNotEqualTo(Result.VALID);
        }
        assertThat(StripeSignature.verify(PAYLOAD, null, SECRET, NOW, TOLERANCE)).isEqualTo(Result.MALFORMED_HEADER);
        assertThat(StripeSignature.verify(null, header(1), SECRET, NOW, TOLERANCE)).isEqualTo(Result.MALFORMED_HEADER);
        assertThat(StripeSignature.verify(PAYLOAD, header(NOW.getEpochSecond()), "", NOW, TOLERANCE)).isEqualTo(Result.MALFORMED_HEADER);
    }
}
