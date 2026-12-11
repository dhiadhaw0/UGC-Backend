package com.yougc.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthEmailTemplatesTest {

    private static final String LINK = "https://app.test/verify-email?token=abc";

    @Test
    void verificationMailIsInTheAccountLanguage() {
        AuthEmailTemplates.Rendered ar = AuthEmailTemplates.emailVerification("ar", "ليلى", LINK);
        assertThat(ar.subject()).contains("تأكيد");
        assertThat(ar.body()).contains("ليلى").contains(LINK).doesNotContain("Bonjour").doesNotContain("Hello");

        AuthEmailTemplates.Rendered en = AuthEmailTemplates.emailVerification("en", "Jane", LINK);
        assertThat(en.body()).startsWith("Hello Jane").contains(LINK).doesNotContain("Bonjour");

        AuthEmailTemplates.Rendered fr = AuthEmailTemplates.emailVerification("fr", null, LINK);
        assertThat(fr.body()).startsWith("Bonjour,").contains(LINK);
    }

    @Test
    void unknownOrMissingLocaleFallsBackToFrench() {
        assertThat(AuthEmailTemplates.passwordReset(null, "A", LINK).subject()).contains("Réinitialisation");
        assertThat(AuthEmailTemplates.passwordReset("de", "A", LINK).subject()).contains("Réinitialisation");
    }

    @Test
    void passwordResetMailCarriesTheLinkInEveryLanguage() {
        for (String locale : new String[]{"fr", "en", "ar"}) {
            AuthEmailTemplates.Rendered mail = AuthEmailTemplates.passwordReset(locale, "A", LINK);
            assertThat(mail.subject()).isNotBlank();
            assertThat(mail.body()).contains(LINK);
        }
    }
}
