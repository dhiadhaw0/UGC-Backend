package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.repository.RefreshTokenRepository;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rotation, révocation et réutilisation des refresh tokens. */
class RefreshTokenFlowIT extends AbstractApiTest {

    @Autowired
    RefreshTokenRepository refreshTokens;

    @Test
    void refreshRotatesTheTokenAndTheOldOneBecomesUnusable() throws Exception {
        Account brand = registerBrand("Acme");

        JsonNode rotated = body(postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty()));

        String newRefresh = rotated.get("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(brand.refreshToken());
        // le nouvel access token fonctionne
        getJson("/api/v1/me", rotated.get("accessToken").asText()).andExpect(status().isOk());
        // l'ancien refresh token est révoqué
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isUnauthorized());
        // et le nouveau n'est plus valable non plus : la réutilisation a coupé toutes les sessions
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", newRefresh))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reusingARotatedTokenRevokesEveryActiveSessionOfTheUser() throws Exception {
        Account brand = registerBrand("Acme");
        Account secondDevice = login(brand.email(), PASSWORD);
        assertThat(refreshTokens.countActiveForUser(brand.userId(), clock.instant())).isEqualTo(2);

        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken())).andExpect(status().isOk());
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REUSED"));

        assertThat(refreshTokens.countActiveForUser(brand.userId(), clock.instant())).isZero();
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", secondDevice.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokensAreStoredHashedNeverInClear() throws Exception {
        Account brand = registerBrand("Acme");

        assertThat(refreshTokens.findByTokenHash(brand.refreshToken())).isEmpty();
        assertThat(refreshTokens.findByTokenHash(TokenHasherAccess.hash(brand.refreshToken()))).isPresent();
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/auth/logout", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isNoContent());

        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutIsIdempotentAndRevealsNothingAboutUnknownTokens() throws Exception {
        postJson("/api/v1/auth/logout", null, Map.of("refreshToken", "does-not-exist"))
                .andExpect(status().isNoContent());
    }

    @Test
    void expiredRefreshTokenIsRejected() throws Exception {
        Account brand = registerBrand("Acme");

        clock.advance(Duration.ofDays(31));

        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void garbageRefreshTokenIsRejected() throws Exception {
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", "garbage"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        postJson("/api/v1/auth/refresh", null, Map.of()).andExpect(status().isBadRequest());
    }

    /** Petit pont pour hacher un jeton comme le fait le service. */
    private static final class TokenHasherAccess {
        static String hash(String raw) {
            return com.yougc.util.TokenHasher.sha256Hex(raw);
        }
    }
}
