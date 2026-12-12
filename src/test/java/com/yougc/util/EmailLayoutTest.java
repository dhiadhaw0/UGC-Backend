package com.yougc.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Gabarit HTML des e-mails : échappement, bouton sûr, langue et sens de lecture. */
class EmailLayoutTest {

    @Test
    void everyInsertedTextIsEscaped() {
        String html = EmailLayout.html("fr", "Mission <script>alert(1)</script>", "Bonjour & \"bienvenue\"\n\nLigne <b>deux</b>",
                EmailLayout.Cta.OPEN_APP, "https://app.example/notifications");
        assertThat(html).doesNotContain("<script>").doesNotContain("<b>");
        assertThat(html).contains("&lt;script&gt;").contains("Bonjour &amp; &quot;bienvenue&quot;").contains("&lt;b&gt;deux&lt;/b&gt;");
    }

    @Test
    void paragraphsAreSeparatedByBlankLinesAndLinesKeepTheirBreaks() {
        String html = EmailLayout.html("fr", "Titre", "Un\ndeux\n\nTrois", null, null);
        assertThat(html).contains("Un<br>deux").contains(">Trois</p>");
        assertThat(html.split("<p style", -1).length - 1).isEqualTo(3); // 2 paragraphes + le pied
    }

    @Test
    void buttonOnlyForHttpLinks() {
        assertThat(EmailLayout.html("fr", "T", "B", EmailLayout.Cta.OPEN_APP, "https://yougc.tn/notifications"))
                .contains("href=\"https://yougc.tn/notifications\"").contains("Ouvrir YouGC");
        assertThat(EmailLayout.html("fr", "T", "B", EmailLayout.Cta.OPEN_APP, "http://localhost:3000/x")).contains("<a href=");
        for (String bad : new String[] {"javascript:alert(1)", "data:text/html,x", "//evil.example", "", null}) {
            assertThat(EmailLayout.html("fr", "T", "B", EmailLayout.Cta.OPEN_APP, bad)).doesNotContain("<a href=");
        }
        // une adresse qui tente de sortir de l'attribut est échappée
        assertThat(EmailLayout.html("fr", "T", "B", EmailLayout.Cta.OPEN_APP, "https://x.example/\" onclick=\"evil()"))
                .doesNotContain("\" onclick=\"");
    }

    @Test
    void languageAndReadingDirectionFollowTheRecipient() {
        String ar = EmailLayout.html("ar", "عرض جديد", "نص", EmailLayout.Cta.VERIFY_EMAIL, "https://yougc.tn/v");
        assertThat(ar).contains("lang=\"ar\"").contains("dir=\"rtl\"").contains("text-align:right").contains("تأكيد بريدي الإلكتروني")
                .contains("الإعدادات");
        String en = EmailLayout.html("en", "New offer", "Text", EmailLayout.Cta.RESET_PASSWORD, "https://yougc.tn/r");
        assertThat(en).contains("lang=\"en\"").contains("dir=\"ltr\"").contains("Choose a new password").contains("Settings");
        // langue inconnue : français
        assertThat(EmailLayout.html("de", "T", "B", null, null)).contains("lang=\"fr\"").contains("Réglages");
        assertThat(EmailLayout.html(null, "T", "B", null, null)).contains("lang=\"fr\"");
    }

    @Test
    void nullBodyAndTitleDoNotBreakTheLayout() {
        assertThat(EmailLayout.html("fr", "Titre", null, null, null)).contains("<h1").contains("Titre");
    }
}
