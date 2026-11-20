package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.config.StripeProperties;
import com.yougc.exception.ApiException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Adaptateur Stripe (REST, sans SDK) : chaque écriture porte une {@code Idempotency-Key} (rejouer un appel ne
 * crée jamais un 2e paiement / transfert / remboursement), avec timeouts et nouvelles tentatives sur erreur réseau,
 * 429 et 5xx. Une erreur 4xx de Stripe n'est jamais rejouée.
 * Aucune donnée de carte ne transite ici : le client confirme le PaymentIntent avec Stripe Elements.
 */
@Service
public class StripeGateway {

    private static final Logger log = LoggerFactory.getLogger(StripeGateway.class);

    public record PaymentIntentData(String id, String clientSecret, String status, long amount) {
    }

    public record TransferData(String id, long amount) {
    }

    public record RefundData(String id, String status) {
    }

    public record AccountData(String id, boolean chargesEnabled, boolean payoutsEnabled, boolean detailsSubmitted,
                              boolean restricted) {
    }

    public record AccountLinkData(String url, Instant expiresAt) {
    }

    private final StripeProperties props;
    private final RestClient client;
    private final CircuitBreaker breaker;
    private final MeterRegistry metrics;

    public StripeGateway(StripeProperties props, CircuitBreakerRegistry breakers, MeterRegistry metrics) {
        this.props = props;
        this.metrics = metrics;
        // Seules les pannes (réseau, 5xx, 429) ouvrent le circuit : un refus 4xx de Stripe prouve qu'il répond.
        this.breaker = breakers.circuitBreaker("stripe", CircuitBreakerConfig.custom()
                .slidingWindowSize(props.circuitWindow())
                .minimumNumberOfCalls(props.circuitMinCalls())
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(props.circuitOpenSeconds()))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build());
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.readTimeoutMs()));
        this.client = RestClient.builder()
                .baseUrl(props.apiBase())
                .requestFactory(factory)
                .defaultHeader("Stripe-Version", props.apiVersion())
                .build();
    }

    // ------------------------------------------------------------------ opérations

    public PaymentIntentData createPaymentIntent(long amountCents, String currency, String transferGroup,
                                                 Map<String, String> metadata, String idempotencyKey) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("amount", Long.toString(amountCents));
        f.add("currency", currency.toLowerCase(Locale.ROOT));
        f.add("automatic_payment_methods[enabled]", "true");
        f.add("transfer_group", transferGroup);
        metadata.forEach((k, v) -> f.add("metadata[" + k + "]", v));
        return toPaymentIntent(post("/v1/payment_intents", f, idempotencyKey));
    }

    public PaymentIntentData retrievePaymentIntent(String id) {
        return toPaymentIntent(get("/v1/payment_intents/" + id));
    }

    public PaymentIntentData cancelPaymentIntent(String id, String idempotencyKey) {
        return toPaymentIntent(post("/v1/payment_intents/" + id + "/cancel", new LinkedMultiValueMap<>(), idempotencyKey));
    }

    /** Transfert de la plateforme vers le compte connecté du créateur (libération du séquestre). */
    public TransferData createTransfer(long amountCents, String currency, String destinationAccount,
                                       String transferGroup, Map<String, String> metadata, String idempotencyKey) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("amount", Long.toString(amountCents));
        f.add("currency", currency.toLowerCase(Locale.ROOT));
        f.add("destination", destinationAccount);
        f.add("transfer_group", transferGroup);
        metadata.forEach((k, v) -> f.add("metadata[" + k + "]", v));
        JsonNode n = post("/v1/transfers", f, idempotencyKey);
        return new TransferData(text(n, "id"), n.path("amount").asLong());
    }

    public RefundData refund(String paymentIntentId, long amountCents, Map<String, String> metadata, String idempotencyKey) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("payment_intent", paymentIntentId);
        f.add("amount", Long.toString(amountCents));
        metadata.forEach((k, v) -> f.add("metadata[" + k + "]", v));
        JsonNode n = post("/v1/refunds", f, idempotencyKey);
        return new RefundData(text(n, "id"), n.path("status").asText("pending"));
    }

    public AccountData createExpressAccount(String email, String country, Map<String, String> metadata, String idempotencyKey) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("type", "express");
        if (country != null) {
            f.add("country", country);
        }
        if (email != null) {
            f.add("email", email);
        }
        f.add("capabilities[transfers][requested]", "true");
        metadata.forEach((k, v) -> f.add("metadata[" + k + "]", v));
        return toAccount(post("/v1/accounts", f, idempotencyKey));
    }

    public AccountData retrieveAccount(String accountId) {
        return toAccount(get("/v1/accounts/" + accountId));
    }

    public AccountLinkData createAccountLink(String accountId, String refreshUrl, String returnUrl) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("account", accountId);
        f.add("refresh_url", refreshUrl);
        f.add("return_url", returnUrl);
        f.add("type", "account_onboarding");
        JsonNode n = post("/v1/account_links", f, null);
        return new AccountLinkData(text(n, "url"), Instant.ofEpochSecond(n.path("expires_at").asLong()));
    }

    // ------------------------------------------------------------------ HTTP

    private JsonNode post(String path, MultiValueMap<String, String> form, String idempotencyKey) {
        return execute(() -> client.post().uri(path)
                .header("Authorization", "Bearer " + props.secretKey())
                .headers(h -> {
                    if (idempotencyKey != null) {
                        h.add("Idempotency-Key", idempotencyKey);
                    }
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class), idempotencyKey != null || path.equals("/v1/account_links"), path);
    }

    private JsonNode get(String path) {
        return execute(() -> client.get().uri(path)
                .header("Authorization", "Bearer " + props.secretKey())
                .retrieve()
                .body(JsonNode.class), true, path);
    }

    /** @param retryable le rejeu est sans danger (lecture ou écriture protégée par une clé d'idempotence) */
    private JsonNode execute(java.util.function.Supplier<JsonNode> call, boolean retryable, String path) {
        if (!props.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENTS_NOT_CONFIGURED",
                    "The payment provider is not configured");
        }
        String operation = operationOf(path);
        // Circuit ouvert : on échoue tout de suite (pas de transaction bloquée pendant des timeouts) ; le client réessaiera.
        if (!breaker.tryAcquirePermission()) {
            record(operation, "circuit_open", 0);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_PROVIDER_UNAVAILABLE",
                    "The payment provider is temporarily unavailable, please retry shortly");
        }
        long started = System.nanoTime();
        boolean recorded = false;
        try {
            int attempts = 1 + (retryable ? Math.max(0, props.maxRetries()) : 0);
            RuntimeException last = null;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                try {
                    JsonNode body = call.get();
                    if (body == null) {
                        throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_ERROR", "Empty response from the payment provider");
                    }
                    breaker.onSuccess(System.nanoTime() - started, TimeUnit.NANOSECONDS);
                    recorded = true;
                    record(operation, "success", started);
                    return body;
                } catch (HttpStatusCodeException e) {
                    if (!isTransient(e.getStatusCode())) {
                        breaker.onSuccess(System.nanoTime() - started, TimeUnit.NANOSECONDS); // Stripe répond : le service est up
                        recorded = true;
                        record(operation, "rejected", started);
                        throw rejected(e, path); // 4xx : demande invalide ou refusée, inutile de rejouer
                    }
                    last = e;
                } catch (RestClientException e) {
                    last = e; // réseau, timeout, connexion coupée, réponse illisible : une panne, comme un 5xx
                }
                log.warn("Stripe call {} failed (attempt {}/{}): {}", path, attempt, attempts, last.getMessage());
                if (attempt < attempts) {
                    sleep(props.retryBackoffMs() * attempt);
                }
            }
            breaker.onError(System.nanoTime() - started, TimeUnit.NANOSECONDS, last);
            recorded = true;
            record(operation, "unavailable", started);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_UNAVAILABLE",
                    "The payment provider is temporarily unavailable, please retry");
        } finally {
            if (!recorded) {
                breaker.releasePermission(); // sortie inattendue (réponse vide...) : la permission demandée est rendue
            }
        }
    }

    private void record(String operation, String outcome, long startedNanos) {
        Timer.builder("yougc.stripe.calls").tag("operation", operation).tag("outcome", outcome)
                .description("Appels à Stripe, par opération et issue").register(metrics)
                .record(startedNanos == 0 ? 0 : System.nanoTime() - startedNanos, TimeUnit.NANOSECONDS);
    }

    /** Opération sans identifiants (faible cardinalité) : {@code /v1/payment_intents/pi_1/cancel} → {@code payment_intents.cancel}. */
    static String operationOf(String path) {
        String[] seg = path.split("\\?")[0].split("/");
        String resource = seg.length > 2 ? seg[2] : "unknown";
        return seg.length >= 5 ? resource + "." + seg[4] : resource;
    }

    private static boolean isTransient(HttpStatusCode status) {
        return status.is5xxServerError() || status.value() == 429;
    }

    private ApiException rejected(HttpStatusCodeException e, String path) {
        String message = "The payment provider rejected the request";
        try {
            JsonNode error = new com.fasterxml.jackson.databind.ObjectMapper().readTree(e.getResponseBodyAsString()).path("error");
            if (error.hasNonNull("message")) {
                message = error.get("message").asText();
            }
        } catch (Exception ignored) {
            // corps non JSON : message générique
        }
        log.warn("Stripe rejected {} with {}: {}", path, e.getStatusCode().value(), message);
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_PROVIDER_REJECTED", message);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ mapping

    private static PaymentIntentData toPaymentIntent(JsonNode n) {
        return new PaymentIntentData(text(n, "id"), n.path("client_secret").asText(null), n.path("status").asText(),
                n.path("amount").asLong());
    }

    private static AccountData toAccount(JsonNode n) {
        boolean restricted = n.path("requirements").hasNonNull("disabled_reason");
        return new AccountData(text(n, "id"), n.path("charges_enabled").asBoolean(), n.path("payouts_enabled").asBoolean(),
                n.path("details_submitted").asBoolean(), restricted);
    }

    private static String text(JsonNode n, String field) {
        if (!n.hasNonNull(field)) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_ERROR", "Unexpected response from the payment provider");
        }
        return n.get(field).asText();
    }
}
