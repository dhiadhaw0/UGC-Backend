package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.yougc.config.FcmProperties;
import com.yougc.enums.NotificationType;
import com.yougc.support.AbstractApiTest;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Push FCM (API HTTP v1) contre un faux Google : échange du compte de service contre un jeton OAuth (JWT RS256 vérifié avec
 * la clé publique), mise en cache du jeton, nouvel essai après un 401, oubli des appareils désinscrits, pannes sans
 * conséquence pour la requête de l'utilisateur. Rien n'est vérifié contre le vrai Firebase.
 */
@TestPropertySource(properties = {"yougc.fcm.enabled=true", "yougc.fcm.project-id=yougc-test"})
class FcmPushSenderIT extends AbstractApiTest {

    private static final KeyPair KEYS;
    private static final String CLIENT_EMAIL = "push@yougc-test.iam.gserviceaccount.com";

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KEYS = generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String serviceAccount(String tokenUri) throws Exception {
        String pem = "-----BEGIN " + "PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(KEYS.getPrivate().getEncoded())
                + "\n-----END " + "PRIVATE KEY-----\n";
        String json = new ObjectMapper().writeValueAsString(Map.of("type", "service_account", "project_id", "yougc-test",
                "client_email", CLIENT_EMAIL, "private_key", pem, "token_uri", tokenUri));
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    @DynamicPropertySource
    static void fcm(DynamicPropertyRegistry registry) {
        registry.add("yougc.fcm.api-base", WIREMOCK::baseUrl);
        registry.add("yougc.fcm.service-account-base64", () -> {
            try {
                return serviceAccount(WIREMOCK.baseUrl() + "/oauth2/token");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired
    private NotificationService notifications;
    @Autowired
    private PushSender pushSender;
    @Autowired
    private CircuitBreakerRegistry breakers;

    private static final String SEND = "/v1/projects/yougc-test/messages:send";

    @org.junit.jupiter.api.BeforeEach
    void forgetCachedAccessToken() {
        ((FcmPushSender) pushSender).invalidateAccessToken(); // l'expéditeur est un singleton partagé par les tests
    }

    private void stubToken(String accessToken) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/oauth2/token")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"" + accessToken + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}")));
    }

    private void registerDevice(Account who, String token) throws Exception {
        postJson("/api/v1/devices", who.accessToken(), Map.of("token", token, "platform", "ANDROID")).andExpect(status().isNoContent());
    }

    private long devices(String token) {
        return jdbc.queryForObject("SELECT count(*) FROM device_tokens WHERE token = ?", Long.class, token);
    }

    private void notifyUser(Account who) {
        notifications.notify(who.userId(), NotificationType.DEADLINE_REMINDER, "24 h", Map.of("bookingId", "b-123", "hoursBefore", 24));
    }

    @Test
    void theRealSenderIsActiveInsteadOfTheLoggingOne() {
        assertThat(pushSender).isInstanceOf(FcmPushSender.class);
    }

    @Test
    void aNotificationReachesFcmWithAnOAuthTokenSignedByTheServiceAccount() throws Exception {
        stubToken("ya29.first");
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).willReturn(aResponse().withStatus(200).withBody("{\"name\":\"projects/yougc-test/messages/1\"}")));
        Account creator = registerCreator("Push créateur", "PHOTOGRAPHER");
        String device = "device-" + UUID.randomUUID();
        registerDevice(creator, device);

        notifyUser(creator);
        notifyUser(creator);

        // le jeton d'accès est mis en cache : un seul échange pour deux envois
        assertThat(WIREMOCK.findAll(postRequestedFor(urlPathEqualTo("/oauth2/token")))).hasSize(1);
        var sends = WIREMOCK.findAll(postRequestedFor(urlPathEqualTo(SEND)));
        assertThat(sends).hasSize(2);
        assertThat(sends.get(0).getHeader("Authorization")).isEqualTo("Bearer ya29.first");
        JsonNode message = new ObjectMapper().readTree(sends.get(0).getBodyAsString()).get("message");
        assertThat(message.get("token").asText()).isEqualTo(device);
        assertThat(message.get("notification").get("title").asText()).isNotBlank();
        assertThat(message.get("data").get("bookingId").asText()).isEqualTo("b-123");
        assertThat(message.get("data").get("hoursBefore").asText()).isEqualTo("24"); // FCM n'accepte que des chaînes
        assertThat(message.get("android").get("priority").asText()).isEqualTo("HIGH");

        // l'assertion envoyée à Google est un JWT RS256 valide du compte de service
        String form = WIREMOCK.findAll(postRequestedFor(urlPathEqualTo("/oauth2/token"))).get(0).getBodyAsString();
        assertThat(form).contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer");
        String assertion = URLDecoder.decode(form.replaceAll(".*assertion=", ""), StandardCharsets.UTF_8);
        SignedJWT jwt = SignedJWT.parse(assertion);
        assertThat(jwt.verify(new RSASSAVerifier((RSAPublicKey) KEYS.getPublic()))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo(CLIENT_EMAIL);
        assertThat(jwt.getJWTClaimsSet().getStringClaim("scope")).isEqualTo("https://www.googleapis.com/auth/firebase.messaging");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly(WIREMOCK.baseUrl() + "/oauth2/token");
    }

    @Test
    void aRevokedAccessTokenIsRenewedOnceAndTheSendIsRetried() throws Exception {
        WIREMOCK.stubFor(post(urlPathEqualTo("/oauth2/token")).inScenario("renew").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"old\",\"expires_in\":3600}")).willSetStateTo("renewed"));
        WIREMOCK.stubFor(post(urlPathEqualTo("/oauth2/token")).inScenario("renew").whenScenarioStateIs("renewed")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"new\",\"expires_in\":3600}")));
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).withHeader("Authorization", equalTo("Bearer old")).willReturn(aResponse().withStatus(401)));
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).withHeader("Authorization", equalTo("Bearer new")).willReturn(aResponse().withStatus(200).withBody("{}")));
        Account creator = registerCreator("Push renouvelé", "PHOTOGRAPHER");
        String device = "device-" + UUID.randomUUID();
        registerDevice(creator, device);
        pushSender.send(device, "t", "b", Map.of());
        pushSender.send(device, "t", "b", Map.of());

        assertThat(WIREMOCK.findAll(postRequestedFor(urlPathEqualTo(SEND)).withHeader("Authorization", equalTo("Bearer new"))))
                .isNotEmpty();
        assertThat(devices(device)).isEqualTo(1);
    }

    @Test
    void aDeviceFcmDoesNotKnowAnymoreIsForgotten() throws Exception {
        stubToken("ya29.any");
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                .withBody("{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}")));
        Account creator = registerCreator("Push désinscrit", "PHOTOGRAPHER");
        String device = "device-" + UUID.randomUUID();
        registerDevice(creator, device);
        assertThat(devices(device)).isEqualTo(1);

        notifyUser(creator);

        assertThat(devices(device)).as("l'appareil désinscrit est supprimé").isZero();
    }

    @Test
    void anInvalidRegistrationTokenIsAlsoForgotten() throws Exception {
        stubToken("ya29.any");
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                .withBody("{\"error\":{\"code\":400,\"status\":\"INVALID_ARGUMENT\",\"message\":\"The registration token is not a valid FCM registration token\"}}")));
        Account creator = registerCreator("Push invalide", "PHOTOGRAPHER");
        String device = "device-" + UUID.randomUUID();
        registerDevice(creator, device);

        notifyUser(creator);

        assertThat(devices(device)).isZero();
    }

    @Test
    void aFcmOutageNeverBreaksTheNotificationAndKeepsTheDevice() throws Exception {
        stubToken("ya29.any");
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).willReturn(aResponse().withStatus(503)));
        Account creator = registerCreator("Push panne", "PHOTOGRAPHER");
        String device = "device-" + UUID.randomUUID();
        registerDevice(creator, device);

        notifyUser(creator); // aucune exception : le push est un effet secondaire

        assertThat(devices(device)).isEqualTo(1);
        assertThat(body(getJson("/api/v1/notifications", creator.accessToken()).andExpect(status().isOk())).get("content")).isNotEmpty(); // la notification in-app existe
    }

    @Test
    void anOtherClientErrorIsReportedAndKeepsTheDevice() throws Exception {
        stubToken("ya29.any");
        WIREMOCK.stubFor(post(urlPathEqualTo(SEND)).willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                .withBody("{\"error\":{\"code\":403,\"status\":\"PERMISSION_DENIED\",\"message\":\"Missing permission\"}}")));
        String device = "device-" + UUID.randomUUID();
        Account creator = registerCreator("Push refusé", "PHOTOGRAPHER");
        registerDevice(creator, device);

        assertThatThrownBy(() -> pushSender.send(device, "t", "b", Map.of())).isInstanceOf(org.springframework.web.client.HttpClientErrorException.class);
        assertThat(devices(device)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ configuration

    @Test
    void enablingFcmWithoutCredentialsFailsFast() {
        FcmProperties empty = new FcmProperties(true, "", "", "https://fcm.googleapis.com", 1000, 1000);
        assertThatThrownBy(() -> new FcmPushSender(empty, breakers, new SimpleMeterRegistry(), event -> { }, new ObjectMapper(), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("FCM_SERVICE_ACCOUNT_BASE64");
    }

    @Test
    void invalidCredentialsFailFast() {
        FcmProperties bad = new FcmProperties(true, "p", Base64.getEncoder().encodeToString("{\"client_email\":\"x\"}".getBytes()),
                "https://fcm.googleapis.com", 1000, 1000);
        assertThatThrownBy(() -> new FcmPushSender(bad, breakers, new SimpleMeterRegistry(), event -> { }, new ObjectMapper(), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not a valid Firebase service account");
    }

}
