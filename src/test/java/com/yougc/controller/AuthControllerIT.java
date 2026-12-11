package com.yougc.controller;

import com.yougc.repository.LoginEventRepository;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerIT extends AbstractApiTest {

    @Autowired
    LoginEventRepository loginEvents;

    private Map<String, Object> brandRegistration(String email) {
        return Map.of("email", email, "password", PASSWORD, "userType", "BRAND",
                "firstName", "Jane", "companyName", "Acme");
    }

    // ---- POST /auth/register ----

    @Test
    void registerBrandCreatesAccountProfileAndSendsVerificationMail() throws Exception {
        String email = uniqueEmail("reg");

        postJson("/api/v1/auth/register", null, brandRegistration(email))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.userType").value("BRAND"))
                .andExpect(jsonPath("$.emailVerificationRequired").value(true))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertThat(mailbox.sentTo(email)).hasSize(1);
        assertThat(mailbox.sentTo(email).get(0).body()).contains("/verify-email?token=");
        assertThat(mailbox.lastToken(email)).isPresent();
    }

    @Test
    void registrationLocaleSelectsTheLanguageOfTheVerificationMail() throws Exception {
        String arabic = uniqueEmail("ar");
        Map<String, Object> body = new java.util.HashMap<>(brandRegistration(arabic));
        body.put("locale", "ar");
        postJson("/api/v1/auth/register", null, body).andExpect(status().isCreated());
        assertThat(mailbox.sentTo(arabic).get(0).subject()).isEqualTo("YouGC — تأكيد بريدك الإلكتروني");
        assertThat(mailbox.lastToken(arabic)).isPresent();

        String english = uniqueEmail("en");
        Map<String, Object> en = new java.util.HashMap<>(brandRegistration(english));
        en.put("locale", "en");
        postJson("/api/v1/auth/register", null, en).andExpect(status().isCreated());
        assertThat(mailbox.sentTo(english).get(0).subject()).isEqualTo("YouGC — Confirm your e-mail");

        Map<String, Object> unsupported = new java.util.HashMap<>(brandRegistration(uniqueEmail("de")));
        unsupported.put("locale", "de");
        postJson("/api/v1/auth/register", null, unsupported).andExpect(status().isBadRequest());
    }

    @Test
    void passwordResetMailFollowsTheAccountLanguage() throws Exception {
        String email = uniqueEmail("arreset");
        Map<String, Object> body = new java.util.HashMap<>(brandRegistration(email));
        body.put("locale", "ar");
        postJson("/api/v1/auth/register", null, body).andExpect(status().isCreated());
        mailbox.clear();

        postJson("/api/v1/auth/forgot-password", null, Map.of("email", email)).andExpect(status().isNoContent());

        assertThat(mailbox.sentTo(email).get(0).subject()).isEqualTo("YouGC — إعادة تعيين كلمة المرور");
        assertThat(mailbox.lastToken(email)).isPresent();
    }

    @Test
    void tunisianPhoneNumbersNeedEightDigitsAfterTheCountryCode() throws Exception {
        for (String valid : new String[]{"+216 22 123 456", "+21622123456", "0021622123456", "+33 6 12 34 56 78"}) {
            Map<String, Object> ok = new java.util.HashMap<>(brandRegistration(uniqueEmail("ph")));
            ok.put("phone", valid);
            postJson("/api/v1/auth/register", null, ok).andExpect(status().isCreated());
        }
        for (String invalid : new String[]{"+216 22 123", "+216 22 123 4567", "+216"}) {
            Map<String, Object> bad = new java.util.HashMap<>(brandRegistration(uniqueEmail("ph")));
            bad.put("phone", invalid);
            postJson("/api/v1/auth/register", null, bad)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("phone"));
        }
    }

    @Test
    void registerCreatorAlsoCreatesTheCreatorProfileInPendingState() throws Exception {
        Account creator = registerCreator("Élodie Martin", "PHOTOGRAPHER");

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Élodie Martin"))
                .andExpect(jsonPath("$.username").value(org.hamcrest.Matchers.startsWith("elodie_martin")))
                .andExpect(jsonPath("$.primaryRole").value("PHOTOGRAPHER"))
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    }

    @Test
    void registeringTheSameEmailInAnyCaseIsRejected() throws Exception {
        String email = uniqueEmail("dup");
        postJson("/api/v1/auth/register", null, brandRegistration(email)).andExpect(status().isCreated());

        postJson("/api/v1/auth/register", null, brandRegistration(email.toUpperCase()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void registrationInputsAreValidated() throws Exception {
        String email = uniqueEmail("val");
        // mot de passe trop faible
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", "short", "userType", "BRAND",
                "companyName", "Acme"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
        // e-mail invalide
        postJson("/api/v1/auth/register", null, Map.of("email", "not-an-email", "password", PASSWORD,
                "userType", "BRAND", "companyName", "Acme")).andExpect(status().isBadRequest());
        // on ne peut pas s'inscrire comme ADMIN
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "ADMIN"))
                .andExpect(status().isBadRequest());
        // une marque sans nom d'entreprise
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "BRAND"))
                .andExpect(status().isBadRequest());
        // un créateur sans rôle principal
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "CREATOR",
                "displayName", "Zoe")).andExpect(status().isBadRequest());
        assertThat(mailbox.sentTo(email)).isEmpty(); // aucune inscription partielle, aucun e-mail
    }

    // ---- POST /auth/verify-email, /auth/resend-verification ----

    @Test
    void cannotLogInBeforeVerifyingTheEmail() throws Exception {
        String email = uniqueEmail("unverified");
        postJson("/api/v1/auth/register", null, brandRegistration(email)).andExpect(status().isCreated());

        postJson("/api/v1/auth/login", null, Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
    }

    @Test
    void verificationTokenWorksOnceAndInvalidTokensAreRejected() throws Exception {
        String email = uniqueEmail("verify");
        postJson("/api/v1/auth/register", null, brandRegistration(email)).andExpect(status().isCreated());
        String token = mailbox.lastToken(email).orElseThrow();

        postJson("/api/v1/auth/verify-email", null, Map.of("token", "garbage"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        postJson("/api/v1/auth/verify-email", null, Map.of("token", token)).andExpect(status().isNoContent());
        postJson("/api/v1/auth/verify-email", null, Map.of("token", token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        postJson("/api/v1/auth/login", null, Map.of("email", email, "password", PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void expiredVerificationTokenIsRejected() throws Exception {
        String email = uniqueEmail("expired");
        postJson("/api/v1/auth/register", null, brandRegistration(email)).andExpect(status().isCreated());
        String token = mailbox.lastToken(email).orElseThrow();

        clock.advance(Duration.ofHours(49));

        postJson("/api/v1/auth/verify-email", null, Map.of("token", token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void resendVerificationIssuesANewTokenAndInvalidatesTheOldOne() throws Exception {
        String email = uniqueEmail("resend");
        postJson("/api/v1/auth/register", null, brandRegistration(email)).andExpect(status().isCreated());
        String oldToken = mailbox.lastToken(email).orElseThrow();

        postJson("/api/v1/auth/resend-verification", null, Map.of("email", email)).andExpect(status().isNoContent());

        assertThat(mailbox.sentTo(email)).hasSize(2);
        String newToken = mailbox.lastToken(email).orElseThrow();
        assertThat(newToken).isNotEqualTo(oldToken);
        postJson("/api/v1/auth/verify-email", null, Map.of("token", oldToken)).andExpect(status().isBadRequest());
        postJson("/api/v1/auth/verify-email", null, Map.of("token", newToken)).andExpect(status().isNoContent());
    }

    @Test
    void resendVerificationDoesNotRevealWhetherAnAccountExists() throws Exception {
        String unknown = uniqueEmail("ghost");

        postJson("/api/v1/auth/resend-verification", null, Map.of("email", unknown)).andExpect(status().isNoContent());

        assertThat(mailbox.sentTo(unknown)).isEmpty();
    }

    // ---- POST /auth/login ----

    @Test
    void loginReturnsAccessAndRefreshTokens() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/auth/login", null, Map.of("email", brand.email().toUpperCase(), "password", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.userType").value("BRAND"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameAnswer() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", "Wrong-pass-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        postJson("/api/v1/auth/login", null, Map.of("email", uniqueEmail("nobody"), "password", "Wrong-pass-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void accountIsLockedAfterFiveFailuresAndUnlocksAfterTheLockDuration() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, String> bad = Map.of("email", brand.email(), "password", "Wrong-pass-1");

        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", null, bad).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", null, bad)
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        // même avec le bon mot de passe, le compte reste verrouillé
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isLocked());

        clock.advance(Duration.ofMinutes(16));

        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isOk());
    }

    @Test
    void successfulLoginResetsTheFailureCounter() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, String> bad = Map.of("email", brand.email(), "password", "Wrong-pass-1");
        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", null, bad).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isOk());

        // 4 nouveaux échecs ne verrouillent pas : le compteur est reparti de zéro
        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", null, bad).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void loginsAreRecordedInTheJournal() throws Exception {
        Account brand = registerBrand("Acme"); // 1 succès
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", "Wrong-pass-1"))
                .andExpect(status().isUnauthorized());

        assertThat(loginEvents.countByEmailAndSuccess(brand.email(), true)).isEqualTo(1);
        assertThat(loginEvents.countByEmailAndSuccess(brand.email(), false)).isEqualTo(1);
    }

    // ---- accès protégé par le JWT ----

    @Test
    void meRequiresAValidAccessToken() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/me", brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(brand.email()))
                .andExpect(jsonPath("$.userType").value("BRAND"));
        getJson("/api/v1/me", null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        getJson("/api/v1/me", brand.accessToken() + "x").andExpect(status().isUnauthorized());
        getJson("/api/v1/me", "not.a.jwt").andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("UNAUTHENTICATED")));
    }

    @Test
    void expiredAccessTokenIsRejected() throws Exception {
        Account brand = registerBrand("Acme");

        // le décodeur utilise l'horloge système : on émet un jeton à une date lointaine dans le passé
        clock.advance(Duration.ofDays(-1));
        Account old = login(brand.email(), PASSWORD);

        getJson("/api/v1/me", old.accessToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void updateMeChangesTheAccountDetails() throws Exception {
        Account brand = registerBrand("Acme");

        putJson("/api/v1/me", brand.accessToken(), Map.of("firstName", "Marie", "lastName", "Curie",
                "phone", "+33 6 12 34 56 78", "avatarUrl", "https://cdn.example.com/a.png"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Marie"))
                .andExpect(jsonPath("$.phone").value("+33 6 12 34 56 78"));
        putJson("/api/v1/me", brand.accessToken(), Map.of("phone", "not a phone!"))
                .andExpect(status().isBadRequest());
    }
}
