package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Compléments de l'accueil du créateur : vues du profil (anonymes, au-dessus d'un seuil), délai de validation, accès. */
class CreatorHomeIT extends AbstractApiTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Clock clock;

    private JsonNode home(Account creator) throws Exception {
        return body(getJson("/api/v1/creators/me/home", creator.accessToken()).andExpect(status().isOk()));
    }

    private void view(UUID creatorId, UUID brandId, java.time.Instant at) {
        jdbc.update("INSERT INTO creator_viewings (brand_id, creator_id, viewed_at) VALUES (?, ?, ?)", brandId, creatorId, Timestamp.from(at));
    }

    private UUID newBrandId(String name) throws Exception {
        Account brand = registerBrand(name);
        return jdbc.queryForObject("SELECT id FROM brands WHERE user_id = ?", UUID.class, brand.userId());
    }

    @Test
    void aCreatorWithoutViewsSeesNothingNotZero() throws Exception {
        JsonNode h = home(registerCreator("Lina", "VIDEOGRAPHER"));

        assertThat(h.path("profileViewsLast7Days").isMissingNode()).as("null omitted").isTrue();
    }

    @Test
    void viewsAreCountedPerBrandOnlyAboveThePrivacyThresholdAndOnlyThisWeek() throws Exception {
        Account creator = registerCreator("Lina", "VIDEOGRAPHER");
        UUID id = creatorIdOf(creator);
        var now = clock.instant();

        view(id, newBrandId("A"), now.minus(1, ChronoUnit.DAYS));
        view(id, newBrandId("B"), now.minus(2, ChronoUnit.DAYS));
        assertThat(home(creator).path("profileViewsLast7Days").isMissingNode()).as("two brands: still too identifiable").isTrue();

        view(id, newBrandId("C"), now.minus(6, ChronoUnit.DAYS));
        view(id, newBrandId("D"), now.minus(8, ChronoUnit.DAYS)); // trop ancienne
        assertThat(home(creator).get("profileViewsLast7Days").asLong()).isEqualTo(3);

        // jamais d'identité dans la réponse
        assertThat(home(creator).toString()).doesNotContain("brand");
    }

    @Test
    void theValidationDelayIsTheMedianOfRecentValidations() throws Exception {
        // vingt validations « futures » (la taille de l'échantillon) : ce sont les plus récentes, donc les seules prises en compte
        // délais de 1 à 20 jours : médiane = (10 + 11) / 2 = 10,5 jours, arrondie au jour supérieur
        int[] delays = new int[20];
        UUID[] ids = new UUID[delays.length];
        try {
            for (int i = 0; i < delays.length; i++) {
                delays[i] = i + 1;
                Account c = registerCreator("Délai " + i, "VIDEOGRAPHER");
                ids[i] = creatorIdOf(c);
                String day = "2100-01-%02dT00:00:00Z".formatted(i + 1);
                jdbc.update("UPDATE creators SET verified_at = ?::timestamptz, created_at = ?::timestamptz - make_interval(days => ?) WHERE id = ?",
                        day, day, delays[i], ids[i]);
            }
            assertThat(home(registerCreator("Nadia", "VIDEOGRAPHER")).get("estimatedValidationDays").asInt()).isEqualTo(11);
        } finally {
            for (UUID id : ids) {
                if (id != null) {
                    jdbc.update("UPDATE creators SET verified_at = NULL WHERE id = ?", id);
                }
            }
        }
    }

    @Test
    void theFirstValidationIsStampedOnceAndNeverMoved() throws Exception {
        Account admin = adminAccount();
        Account creator = registerCreator("Lina", "VIDEOGRAPHER");
        UUID id = creatorIdOf(creator);
        assertThat(jdbc.queryForObject("SELECT verified_at FROM creators WHERE id = ?", Timestamp.class, id)).isNull();

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "VERIFIED")).andExpect(status().isOk());
        Timestamp first = jdbc.queryForObject("SELECT verified_at FROM creators WHERE id = ?", Timestamp.class, id);
        assertThat(first).isNotNull();

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "REJECTED", "reason", "Test")).andExpect(status().isOk());
        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "VERIFIED")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT verified_at FROM creators WHERE id = ?", Timestamp.class, id)).isEqualTo(first);
    }

    @Test
    void theHomeIsReservedToCreators() throws Exception {
        getJson("/api/v1/creators/me/home", registerBrand("Atlas").accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/home", adminAccount().accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/home", null).andExpect(status().isUnauthorized());
    }
}
