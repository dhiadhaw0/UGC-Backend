package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.yougc.config.FcmProperties;
import com.yougc.event.DeviceEvents.DeviceTokenRejectedEvent;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Envoi de push par Firebase Cloud Messaging (API HTTP v1). Authentification OAuth 2 par compte de service (JWT signé RS256
 * échangé contre un jeton d'accès d'une heure, mis en cache). Un jeton d'appareil refusé par FCM (désinscrit, invalide) est
 * oublié via {@link DeviceTokenRejectedEvent}. Disjoncteur Resilience4j : un FCM en panne n'alourdit pas les requêtes.
 */
@Service
@ConditionalOnProperty(name = "yougc.fcm.enabled", havingValue = "true")
public class FcmPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(FcmPushSender.class);
    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final Duration REFRESH_MARGIN = Duration.ofMinutes(5);

    private final FcmProperties props;
    private final CircuitBreaker breaker;
    private final MeterRegistry metrics;
    private final ApplicationEventPublisher events;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final RestClient http;
    private final String clientEmail;
    private final String tokenUri;
    private final RSAPrivateKey privateKey;

    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.EPOCH;

    public FcmPushSender(FcmProperties props, CircuitBreakerRegistry breakers, MeterRegistry metrics,
                         ApplicationEventPublisher events, ObjectMapper mapper, Clock clock) {
        this.props = props;
        this.breaker = breakers.circuitBreaker("fcm");
        this.metrics = metrics;
        this.events = events;
        this.mapper = mapper;
        this.clock = clock;
        if (props.projectId() == null || props.projectId().isBlank()
                || props.serviceAccountBase64() == null || props.serviceAccountBase64().isBlank()) {
            throw new IllegalStateException("FCM is enabled (yougc.fcm.enabled=true) but FCM_PROJECT_ID or FCM_SERVICE_ACCOUNT_BASE64 is empty");
        }
        try {
            JsonNode account = mapper.readTree(Base64.getDecoder().decode(props.serviceAccountBase64().trim()));
            this.clientEmail = required(account, "client_email");
            this.tokenUri = required(account, "token_uri");
            this.privateKey = parseKey(required(account, "private_key"));
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("FCM_SERVICE_ACCOUNT_BASE64 is not a valid Firebase service account (Base64 of the JSON file)", e);
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeoutMs());
        factory.setReadTimeout(props.readTimeoutMs());
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public void send(String deviceToken, String title, String body, Map<String, Object> data) {
        if (!breaker.tryAcquirePermission()) {
            metrics.counter("yougc.fcm.sent", "outcome", "circuit_open").increment();
            throw new IllegalStateException("FCM circuit breaker is open");
        }
        try {
            post(deviceToken, title, body, data, false);
            breaker.onSuccess(0, TimeUnit.NANOSECONDS);
            metrics.counter("yougc.fcm.sent", "outcome", "success").increment();
        } catch (HttpClientErrorException e) {
            breaker.onSuccess(0, TimeUnit.NANOSECONDS); // une erreur de requête n'est pas une panne du service
            if (isRejectedToken(e)) {
                metrics.counter("yougc.fcm.sent", "outcome", "invalid_token").increment();
                events.publishEvent(new DeviceTokenRejectedEvent(deviceToken));
                return;
            }
            metrics.counter("yougc.fcm.sent", "outcome", "rejected").increment();
            throw e;
        } catch (RestClientException e) {
            breaker.onError(0, TimeUnit.NANOSECONDS, e);
            metrics.counter("yougc.fcm.sent", "outcome", "unavailable").increment();
            throw e;
        }
    }

    private void post(String deviceToken, String title, String body, Map<String, Object> data, boolean retried) {
        Map<String, String> stringData = new LinkedHashMap<>();
        if (data != null) {
            data.forEach((k, v) -> stringData.put(k, String.valueOf(v))); // FCM n'accepte que des chaînes
        }
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("token", deviceToken);
        message.put("notification", Map.of("title", title, "body", body));
        message.put("data", stringData);
        message.put("android", Map.of("priority", "HIGH"));
        try {
            http.post().uri(props.apiBase() + "/v1/projects/" + props.projectId() + "/messages:send")
                    .header("Authorization", "Bearer " + accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("message", message))
                    .retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.Unauthorized e) {
            if (retried) {
                throw e;
            }
            invalidateAccessToken(); // jeton révoqué avant son expiration : un seul nouvel essai
            post(deviceToken, title, body, data, true);
        }
    }

    /** Jeton d'accès OAuth 2, renouvelé 5 minutes avant son expiration. */
    private synchronized String accessToken() {
        Instant now = clock.instant();
        if (accessToken != null && now.isBefore(accessTokenExpiresAt.minus(REFRESH_MARGIN))) {
            return accessToken;
        }
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(clientEmail).subject(clientEmail).audience(tokenUri)
                    .claim("scope", SCOPE).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(), claims);
            jwt.sign(new RSASSASigner(privateKey));
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
            form.add("assertion", jwt.serialize());
            JsonNode response = http.post().uri(tokenUri).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
            accessToken = response == null ? null : response.path("access_token").asText(null);
            if (accessToken == null) {
                throw new IllegalStateException("The Google token endpoint returned no access_token");
            }
            accessTokenExpiresAt = now.plusSeconds(response.path("expires_in").asLong(3600));
            return accessToken;
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the FCM service account assertion", e);
        }
    }

    /** Oublie le jeton d'accès en cache (révoqué côté Google, ou changement de compte de service). */
    synchronized void invalidateAccessToken() {
        accessToken = null;
        accessTokenExpiresAt = Instant.EPOCH;
    }

    /** FCM v1 : jeton désinscrit (404 UNREGISTERED) ou invalide (400 INVALID_ARGUMENT sur le jeton, 403 SENDER_ID_MISMATCH). */
    private boolean isRejectedToken(HttpClientErrorException e) {
        if (e.getStatusCode().value() == 404) {
            return true;
        }
        try {
            JsonNode error = mapper.readTree(e.getResponseBodyAsString()).path("error");
            String status = error.path("status").asText("");
            String message = error.path("message").asText("").toLowerCase(Locale.ROOT);
            if (status.equals("INVALID_ARGUMENT") && message.contains("registration token")) {
                return true;
            }
            for (JsonNode detail : error.path("details")) {
                String code = detail.path("errorCode").asText("");
                if (code.equals("UNREGISTERED") || code.equals("SENDER_ID_MISMATCH")) {
                    return true;
                }
            }
        } catch (IOException notJson) {
            log.debug("FCM error body is not JSON");
        }
        return false;
    }

    private static String required(JsonNode account, String field) {
        String value = account.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalArgumentException("missing " + field);
        }
        return value;
    }

    private static RSAPrivateKey parseKey(String pem) throws GeneralSecurityException {
        String base64 = pem.replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "").replaceAll("\\s", ""); // en-têtes PEM
        return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }
}
