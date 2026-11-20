package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Duration;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Limitation de débit Redis : connexion, inscription, récupération de compte et API par utilisateur. */
@TestPropertySource(properties = {
        "yougc.rate-limit.enabled=true",
        "yougc.rate-limit.login-limit=3",
        "yougc.rate-limit.register-limit=2",
        "yougc.rate-limit.recovery-limit=2",
        "yougc.rate-limit.refresh-limit=2",
        "yougc.rate-limit.api-limit=6"})
class RateLimitIT extends AbstractApiTest {

    private static final String JSON = "application/json";
    private static int offset;

    /** Chaque test vit dans ses propres fenêtres de temps : les compteurs Redis de 127.0.0.1 (fixtures) ne s'additionnent pas. */
    @org.junit.jupiter.api.BeforeEach
    void freshWindows() {
        clock.advance(Duration.ofMinutes(11L * ++offset));
    }

    /** Chaque test utilise sa propre adresse IP : les compteurs Redis sont partagés par toute la classe. */
    private static MockHttpServletRequestBuilder from(String ip, MockHttpServletRequestBuilder request) {
        return request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private ResultActions attemptLogin(String ip, String email) throws Exception {
        return mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/login")).contentType(JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"Wrong-Password-1\"}"));
    }

    @Test
    void loginAttemptsArePerIpAndCountEvenWhenTheyFail() throws Exception {
        for (int i = 1; i <= 3; i++) {
            attemptLogin("10.1.0.1", "nobody@example.com").andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-RateLimit-Limit", "3"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(3 - i)));
        }
        attemptLogin("10.1.0.1", "nobody@example.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/problem+json")))
                .andExpect(header().string("X-RateLimit-Remaining", "0"));
        // une autre adresse n'est pas touchée
        attemptLogin("10.1.0.2", "nobody@example.com").andExpect(status().isUnauthorized());
    }

    @Test
    void theLimitResetsWhenTheWindowEnds() throws Exception {
        for (int i = 0; i < 3; i++) {
            attemptLogin("10.2.0.1", "x@example.com").andExpect(status().isUnauthorized());
        }
        attemptLogin("10.2.0.1", "x@example.com").andExpect(status().isTooManyRequests());
        clock.advance(Duration.ofSeconds(61));
        attemptLogin("10.2.0.1", "x@example.com").andExpect(status().isUnauthorized());
    }

    @Test
    void registrationAndAccountRecoveryAreLimitedSeparately() throws Exception {
        String ip = "10.3.0.1";
        for (int i = 0; i < 2; i++) {
            mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/register")).contentType(JSON)
                    .content("{\"email\":\"" + uniqueEmail("rl") + "\",\"password\":\"" + PASSWORD + "\",\"userType\":\"BRAND\","
                            + "\"companyName\":\"RL\"}")).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/register")).contentType(JSON)
                .content("{\"email\":\"" + uniqueEmail("rl") + "\",\"password\":\"" + PASSWORD + "\",\"userType\":\"BRAND\","
                        + "\"companyName\":\"RL\"}")).andExpect(status().isTooManyRequests());
        // la récupération de compte a son propre compteur : toujours disponible pour cette IP
        for (int i = 0; i < 2; i++) {
            mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/forgot-password")).contentType(JSON)
                    .content("{\"email\":\"someone@example.com\"}")).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/forgot-password")).contentType(JSON)
                .content("{\"email\":\"someone@example.com\"}")).andExpect(status().isTooManyRequests());
        for (int i = 0; i < 2; i++) {
            mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/refresh")).contentType(JSON)
                    .content("{\"refreshToken\":\"nope\"}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(from(ip, MockMvcRequestBuilders.post("/api/v1/auth/refresh")).contentType(JSON)
                .content("{\"refreshToken\":\"nope\"}")).andExpect(status().isTooManyRequests());
    }

    @Test
    void theApiIsLimitedPerAuthenticatedUserNotPerIp() throws Exception {
        Account first = registerBrand("RL One");
        Account second = registerBrand("RL Two");
        String sharedIp = "10.4.0.1"; // deux utilisateurs derrière la même adresse (NAT)
        // l'inscription et les connexions du test ont déjà consommé une partie du compteur : on repart d'une fenêtre neuve
        clock.advance(Duration.ofMinutes(2));
        for (int i = 0; i < 6; i++) {
            mvc.perform(from(sharedIp, MockMvcRequestBuilders.get("/api/v1/me")).header("Authorization", "Bearer " + first.accessToken()))
                    .andExpect(status().isOk());
        }
        mvc.perform(from(sharedIp, MockMvcRequestBuilders.get("/api/v1/me")).header("Authorization", "Bearer " + first.accessToken()))
                .andExpect(status().isTooManyRequests());
        // le second utilisateur, même IP, a son propre quota
        mvc.perform(from(sharedIp, MockMvcRequestBuilders.get("/api/v1/me")).header("Authorization", "Bearer " + second.accessToken()))
                .andExpect(status().isOk());
    }

    @Test
    void anonymousCallsAreLimitedPerIpBeforeTheyReachTheAuthentication() throws Exception {
        for (int i = 0; i < 6; i++) {
            mvc.perform(from("10.5.0.1", MockMvcRequestBuilders.get("/api/v1/me"))).andExpect(status().isUnauthorized());
        }
        mvc.perform(from("10.5.0.1", MockMvcRequestBuilders.get("/api/v1/me"))).andExpect(status().isTooManyRequests());
    }

    @Test
    void healthChecksAndStripeWebhooksAreNeverLimited() throws Exception {
        for (int i = 0; i < 15; i++) {
            mvc.perform(from("10.6.0.1", MockMvcRequestBuilders.get("/api/v1/health"))).andExpect(status().isOk());
            mvc.perform(from("10.6.0.1", MockMvcRequestBuilders.post("/api/v1/webhooks/stripe")).contentType(JSON).content("{}"))
                    .andExpect(status().isBadRequest()); // signature absente : refusé par le webhook lui-même, jamais 429
        }
    }

    @Test
    void preflightRequestsAreNotCounted() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(from("10.7.0.1", MockMvcRequestBuilders.options("/api/v1/auth/login"))
                    .header("Origin", "http://localhost:3000").header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isOk());
        }
        attemptLogin("10.7.0.1", "x@example.com").andExpect(status().isUnauthorized());
    }

    @Test
    void errorBodiesAreSpecCompliant() throws Exception {
        for (int i = 0; i < 4; i++) {
            attemptLogin("10.8.0.1", "y@example.com");
        }
        attemptLogin("10.8.0.1", "y@example.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429)).andExpect(jsonPath("$.title").exists())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("retry in")));
    }
}
