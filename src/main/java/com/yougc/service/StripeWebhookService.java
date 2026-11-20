package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.StripeProperties;
import com.yougc.exception.ApiException;
import com.yougc.util.StripeSignature;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;

/**
 * Webhooks Stripe : signature vérifiée (HMAC + tolérance d'horodatage), puis traitement idempotent.
 * L'événement est enregistré dans {@code stripe_events} (clé unique) DANS la transaction de son traitement :
 * <ul>
 *   <li>rejeu (même event id) → aucun effet, réponse 200 ;</li>
 *   <li>échec du traitement → rollback de tout, y compris de la ligne stripe_events → Stripe réessaiera ;</li>
 *   <li>deux livraisons simultanées → la 2e attend la 1re (verrou d'unicité PostgreSQL) puis constate le doublon.</li>
 * </ul>
 */
@Service
public class StripeWebhookService {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookService.class);

    private final StripeProperties props;
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    private final PaymentService payments;
    private final PayoutAccountService payouts;
    private final Clock clock;
    private final MeterRegistry metrics;

    public StripeWebhookService(StripeProperties props, JdbcClient jdbc, ObjectMapper mapper, PaymentService payments,
                                PayoutAccountService payouts, Clock clock, MeterRegistry metrics) {
        this.props = props;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.payments = payments;
        this.payouts = payouts;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Transactional
    public void handle(String payload, String signatureHeader) {
        if (props.webhookSecret() == null || props.webhookSecret().isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WEBHOOK_NOT_CONFIGURED", "Webhook secret is not configured");
        }
        StripeSignature.Result signature = StripeSignature.verify(payload, signatureHeader, props.webhookSecret(),
                clock.instant(), Duration.ofSeconds(props.webhookToleranceSeconds()));
        if (signature != StripeSignature.Result.VALID) {
            log.warn("Rejected a Stripe webhook: {}", signature);
            count("invalid_signature", "unknown");
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE", "Invalid webhook signature");
        }
        JsonNode event = parse(payload);
        String eventId = event.path("id").asText("");
        String type = event.path("type").asText("");
        if (eventId.isBlank() || type.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "Missing event id or type");
        }
        int inserted = jdbc.sql("INSERT INTO stripe_events (stripe_event_id, type, payload) VALUES (:id, :type, CAST(:payload AS jsonb)) "
                        + "ON CONFLICT (stripe_event_id) DO NOTHING")
                .param("id", eventId).param("type", type).param("payload", payload).update();
        if (inserted == 0) {
            log.info("Stripe event {} ({}) already received: ignored", eventId, type);
            count("duplicate", type);
            return;
        }
        try {
            dispatch(type, event.path("data").path("object"));
        } catch (RuntimeException e) {
            // Tout est annulé (y compris la ligne stripe_events) : Stripe réessaiera. L'alerte « échec de webhook » part d'ici.
            log.error("ALERT Stripe webhook {} ({}) failed and will be retried by Stripe: {}", eventId, type, e.getMessage());
            count("failed", type);
            throw e;
        }
        count("processed", type);
        jdbc.sql("UPDATE stripe_events SET processed_at = :at WHERE stripe_event_id = :id")
                .param("at", Timestamp.from(clock.instant())).param("id", eventId).update();
    }

    private void dispatch(String type, JsonNode object) {
        switch (type) {
            case "payment_intent.succeeded" -> payments.onPaymentSucceeded(object.path("id").asText(),
                    object.path("amount_received").asLong(object.path("amount").asLong()));
            case "payment_intent.canceled" -> payments.onPaymentCanceled(object.path("id").asText());
            case "account.updated" -> payouts.onAccountUpdated(object.path("id").asText(),
                    object.path("charges_enabled").asBoolean(), object.path("payouts_enabled").asBoolean(),
                    object.path("details_submitted").asBoolean(), object.path("requirements").hasNonNull("disabled_reason"));
            default -> log.debug("Stripe event type {} ignored", type);
        }
    }

    private void count(String outcome, String type) {
        metrics.counter("yougc.stripe.webhooks", "outcome", outcome, "type", type).increment();
    }

    private JsonNode parse(String payload) {
        try {
            return mapper.readTree(payload);
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "The webhook body is not valid JSON");
        }
    }
}
