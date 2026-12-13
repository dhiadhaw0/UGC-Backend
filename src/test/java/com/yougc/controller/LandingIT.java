package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.service.PublicStatsService;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accueil public : chiffres de confiance et témoignages (lecture sans connexion, saisie par l'admin avec accord). */
class LandingIT extends AbstractApiTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PublicStatsService stats;

    private static Map<String, Object> testimonial(String language, String author, boolean consent, boolean published,
                                                   String photo) {
        Map<String, Object> m = new HashMap<>();
        m.put("language", language);
        m.put("kind", "BRAND");
        m.put("authorName", author);
        m.put("authorLabel", "Responsable marketing");
        m.put("quote", "Une équipe trouvée en une journée.");
        m.put("photoUrl", photo);
        m.put("consentConfirmed", consent);
        m.put("published", published);
        m.put("sortOrder", 0);
        return m;
    }

    private boolean listed(String language, String author) throws Exception {
        for (JsonNode n : body(getJson("/api/v1/content/testimonials?language=" + language, null)
                .andExpect(status().isOk()))) {
            if (n.get("authorName").asText().equals(author)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void trustFiguresAreReadableWithoutAnAccountAndMatchTheDatabase() throws Exception {
        stats.clearCache();
        JsonNode view = body(getJson("/api/v1/content/stats", null).andExpect(status().isOk()));
        Long creators = jdbc.queryForObject(
                "SELECT count(*) FROM creators WHERE verification_status = 'VERIFIED' AND deleted_at IS NULL", Long.class);
        Long projects = jdbc.queryForObject(
                "SELECT count(*) FROM bookings WHERE status = 'COMPLETED' AND deleted_at IS NULL", Long.class);
        // une valeur à zéro est omise, jamais affichée comme chiffre
        assertThat(view.has("verifiedCreators") ? view.get("verifiedCreators").asLong() : 0L).isEqualTo(creators);
        assertThat(view.has("deliveredProjects") ? view.get("deliveredProjects").asLong() : 0L).isEqualTo(projects);
        for (JsonNode money : view.path("securedFunds")) {
            assertThat(money.get("currency").asText()).hasSize(3);
            assertThat(money.get("amount").decimalValue().signum()).isPositive();
        }
        assertThat(view.toString()).doesNotContain("@");
    }

    @Test
    void anUnpublishedTestimonialIsInvisibleAndPublishingNeedsConsent() throws Exception {
        Account admin = adminAccount();
        String author = "Draft " + System.nanoTime();
        JsonNode created = body(postJson("/api/v1/admin/content/testimonials", admin.accessToken(),
                testimonial("fr", author, false, false, null)).andExpect(status().isCreated()));
        String id = created.get("id").asText();
        assertThat(listed("fr", author)).isFalse();

        postJson("/api/v1/admin/content/testimonials", admin.accessToken(),
                testimonial("fr", author + "x", false, true, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TESTIMONIAL_CONSENT_REQUIRED"));
        putJson("/api/v1/admin/content/testimonials/" + id, admin.accessToken(),
                testimonial("fr", author, false, true, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TESTIMONIAL_CONSENT_REQUIRED"));
        // la base refuse aussi un témoignage publié sans accord
        Integer bad = jdbc.queryForObject("SELECT count(*) FROM testimonials WHERE published AND NOT consent_confirmed",
                Integer.class);
        assertThat(bad).isZero();

        putJson("/api/v1/admin/content/testimonials/" + id, admin.accessToken(),
                testimonial("fr", author, true, true, "https://images.example.test/a.jpg"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        assertThat(listed("fr", author)).isTrue();
        // la vue publique ne porte ni l'accord ni l'état de publication
        for (JsonNode n : body(getJson("/api/v1/content/testimonials?language=fr", null))) {
            assertThat(n.has("consentConfirmed")).isFalse();
            assertThat(n.has("published")).isFalse();
        }

        deleteJson("/api/v1/admin/content/testimonials/" + id, admin.accessToken()).andExpect(status().isNoContent());
        assertThat(listed("fr", author)).isFalse();
    }

    @Test
    void thePhotoMustBeAnHttpsLinkAndOnlyAdminsManageTestimonials() throws Exception {
        Account admin = adminAccount();
        String author = "Photo " + System.nanoTime();
        for (String photo : new String[]{"http://images.example.test/a.jpg", "javascript:alert(1)", "not a link",
                "https://user:pw@images.example.test/a.jpg"}) {
            postJson("/api/v1/admin/content/testimonials", admin.accessToken(),
                    testimonial("fr", author, true, true, photo))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("TESTIMONIAL_PHOTO_INVALID"));
        }
        postJson("/api/v1/admin/content/testimonials", admin.accessToken(), testimonial("de", author, true, true, null))
                .andExpect(status().isBadRequest());

        Account brand = registerBrand("Marque " + System.nanoTime());
        getJson("/api/v1/admin/content/testimonials", brand.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/admin/content/testimonials", brand.accessToken(), testimonial("fr", author, true, true, null))
                .andExpect(status().isForbidden());
        getJson("/api/v1/admin/content/testimonials", null).andExpect(status().isUnauthorized());
    }

    @Test
    void aVisitorGetsTheirLanguageOrFrenchAsFallback() throws Exception {
        Account admin = adminAccount();
        String author = "Langue " + System.nanoTime();
        postJson("/api/v1/admin/content/testimonials", admin.accessToken(), testimonial("fr", author, true, true, null))
                .andExpect(status().isCreated());
        assertThat(listed("fr", author)).isTrue();
        // sans témoignage dans sa langue, un visiteur voit les témoignages français ; avec un, il ne voit que les siens
        int arabic = body(getJson("/api/v1/content/testimonials?language=ar", null)).size();
        if (arabic == 0) {
            fail("fallback expected to expose the French testimonial");
        }
        postJson("/api/v1/admin/content/testimonials", admin.accessToken(),
                testimonial("en", author + " EN", true, true, null)).andExpect(status().isCreated());
        assertThat(listed("en", author + " EN")).isTrue();
        assertThat(listed("en", author)).isFalse();
    }

    private static void fail(String message) {
        throw new AssertionError(message);
    }
}
