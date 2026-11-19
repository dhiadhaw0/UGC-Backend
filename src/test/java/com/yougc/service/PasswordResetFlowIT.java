package com.yougc.service;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordResetFlowIT extends AbstractApiTest {

    private static final String NEW_PASSWORD = "Brand-new-pass-42";

    @Test
    void forgotThenResetChangesThePasswordAndRevokesAllSessions() throws Exception {
        Account brand = registerBrand("Acme");
        mailbox.clear();

        postJson("/api/v1/auth/forgot-password", null, Map.of("email", brand.email())).andExpect(status().isNoContent());
        String token = mailbox.lastToken(brand.email()).orElseThrow();
        assertThat(mailbox.sentTo(brand.email()).get(0).body()).contains("/reset-password?token=");

        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", NEW_PASSWORD))
                .andExpect(status().isNoContent());

        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", NEW_PASSWORD))
                .andExpect(status().isOk());
        // la session ouverte avant le reset est coupée
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void resetTokenIsSingleUse() throws Exception {
        Account brand = registerBrand("Acme");
        postJson("/api/v1/auth/forgot-password", null, Map.of("email", brand.email())).andExpect(status().isNoContent());
        String token = mailbox.lastToken(brand.email()).orElseThrow();

        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", NEW_PASSWORD))
                .andExpect(status().isNoContent());
        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", "Another-pass-77"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void resetTokenExpiresAfterOneHour() throws Exception {
        Account brand = registerBrand("Acme");
        postJson("/api/v1/auth/forgot-password", null, Map.of("email", brand.email())).andExpect(status().isNoContent());
        String token = mailbox.lastToken(brand.email()).orElseThrow();

        clock.advance(Duration.ofMinutes(61));

        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", NEW_PASSWORD))
                .andExpect(status().isBadRequest());
    }

    @Test
    void emailVerificationTokenCannotBeUsedToResetAPassword() throws Exception {
        String email = uniqueEmail("cross");
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "BRAND",
                "companyName", "Acme")).andExpect(status().isCreated());
        String verifyToken = mailbox.lastToken(email).orElseThrow();

        postJson("/api/v1/auth/reset-password", null, Map.of("token", verifyToken, "newPassword", NEW_PASSWORD))
                .andExpect(status().isBadRequest());
    }

    @Test
    void forgotPasswordDoesNotRevealWhetherTheAccountExists() throws Exception {
        String unknown = uniqueEmail("ghost");

        postJson("/api/v1/auth/forgot-password", null, Map.of("email", unknown)).andExpect(status().isNoContent());

        assertThat(mailbox.sentTo(unknown)).isEmpty();
    }

    @Test
    void newPasswordMustSatisfyThePolicy() throws Exception {
        Account brand = registerBrand("Acme");
        postJson("/api/v1/auth/forgot-password", null, Map.of("email", brand.email())).andExpect(status().isNoContent());
        String token = mailbox.lastToken(brand.email()).orElseThrow();

        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", "weak"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void resettingThePasswordUnlocksALockedAccount() throws Exception {
        Account brand = registerBrand("Acme");
        for (int i = 0; i < 5; i++) {
            postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", "Wrong-pass-1"));
        }
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isLocked());
        postJson("/api/v1/auth/forgot-password", null, Map.of("email", brand.email())).andExpect(status().isNoContent());
        String token = mailbox.lastToken(brand.email()).orElseThrow();

        postJson("/api/v1/auth/reset-password", null, Map.of("token", token, "newPassword", NEW_PASSWORD))
                .andExpect(status().isNoContent());

        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", NEW_PASSWORD))
                .andExpect(status().isOk());
    }
}
