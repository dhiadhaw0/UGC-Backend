package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recherche avancée, favoris, listes sauvegardées, récemment vus et recommandations (côté marque). */
class CreatorDiscoveryIT extends AbstractPaymentTest {

    private UUID creator(String role, double rating, int ratingCount, boolean available, boolean verified) {
        return testData.creator(role, "STANDARD", "Tunis", 100, 200, rating, ratingCount, available, verified);
    }

    private void skills(UUID creator, String... values) {
        for (String v : values) {
            jdbc.update("INSERT INTO creator_skills (creator_id, skill) VALUES (?, ?)", creator, v);
        }
    }

    private List<UUID> ids(JsonNode content) {
        List<UUID> out = new ArrayList<>();
        content.forEach(n -> out.add(UUID.fromString(n.get("id").asText())));
        return out;
    }

    private List<UUID> search(Account brand, String query) throws Exception {
        return ids(body(getJson("/api/v1/creators?size=50&" + query, brand.accessToken()).andExpect(status().isOk())).get("content"));
    }

    // ------------------------------------------------------------------ couverture

    private void portfolioItem(UUID creator, String key, String mediaType, int position, String scanStatus) {
        jdbc.update("INSERT INTO files (owner_id, storage_key, mime_type, size_bytes, purpose, scan_status) VALUES (?, ?, ?, 10, 'PORTFOLIO', ?)",
                testData.userIdOf(creator), key, "IMAGE".equals(mediaType) ? "image/png" : "video/mp4", scanStatus);
        jdbc.update("INSERT INTO creator_portfolio_items (creator_id, media_url, storage_key, media_type, position) VALUES (?, ?, ?, ?, ?)",
                creator, "https://cdn.test/" + key, key, mediaType, position);
    }

    private JsonNode searchCard(Account brand, String marker, UUID creator) throws Exception {
        JsonNode content = body(getJson("/api/v1/creators?size=50&q=" + marker, brand.accessToken()).andExpect(status().isOk())).get("content");
        for (JsonNode n : content) {
            if (n.get("id").asText().equals(creator.toString())) {
                return n;
            }
        }
        throw new AssertionError("creator not found in search results");
    }

    @Test
    void theCoverIsTheFirstCleanImageOfThePortfolioAndNeverAVideoOrAnUnscannedFile() throws Exception {
        Account brand = registerBrand("Atlas");
        String m = "cv" + UUID.randomUUID().toString().substring(0, 8);
        UUID withCover = creator("PHOTOGRAPHER", 4.5, 3, true, true);
        UUID noImage = creator("PHOTOGRAPHER", 4.4, 3, true, true);
        for (UUID id : List.of(withCover, noImage)) {
            jdbc.update("UPDATE creators SET bio = ? WHERE id = ?", "Bio " + m, id);
        }
        String k = UUID.randomUUID().toString();
        portfolioItem(withCover, k + "-infected", "IMAGE", 0, "INFECTED"); // jamais
        portfolioItem(withCover, k + "-pending", "IMAGE", 1, "PENDING");   // pas encore analysé : jamais
        portfolioItem(withCover, k + "-video", "VIDEO", 2, "CLEAN");       // pas de vignette de vidéo
        portfolioItem(withCover, k + "-second", "IMAGE", 4, "CLEAN");
        portfolioItem(withCover, k + "-first", "IMAGE", 3, "CLEAN");       // la première image saine dans l'ordre du créateur
        portfolioItem(noImage, k + "-only-video", "VIDEO", 0, "CLEAN");

        assertThat(searchCard(brand, m, withCover).get("coverUrl").asText()).isEqualTo("https://cdn.test/" + k + "-first");
        JsonNode without = searchCard(brand, m, noImage);
        assertThat(without.path("coverUrl").isMissingNode() || without.get("coverUrl").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ recherche avancée

    @Test
    void searchFiltersBySkillLanguageSectorTurnaroundAndMinimumRating() throws Exception {
        Account brand = registerBrand("Atlas");
        String m = "mk" + UUID.randomUUID().toString().substring(0, 8);
        UUID a = creator("PHOTOGRAPHER", 4.8, 10, true, true);
        UUID b = creator("PHOTOGRAPHER", 3.9, 10, true, true);
        UUID c = creator("PHOTOGRAPHER", 5.0, 0, true, true); // aucune note : jamais « 5 étoiles »
        for (UUID id : List.of(a, b, c)) {
            jdbc.update("UPDATE creators SET bio = ? WHERE id = ?", "Bio " + m, id);
        }
        skills(a, "Retouche Photoshop");
        skills(b, "Montage");
        jdbc.update("INSERT INTO creator_languages (creator_id, language) VALUES (?, 'ar'), (?, 'fr')", a, b);
        jdbc.update("INSERT INTO creator_sectors (creator_id, sector) VALUES (?, 'FASHION'), (?, 'FOOD')", a, b);
        jdbc.update("UPDATE creators SET turnaround_days = 3 WHERE id = ?", a);
        jdbc.update("UPDATE creators SET turnaround_days = 10 WHERE id = ?", b);

        assertThat(search(brand, "q=" + m)).containsExactlyInAnyOrder(a, b, c);
        assertThat(search(brand, "q=" + m + "&skill=photoshop")).containsExactly(a);
        assertThat(search(brand, "q=" + m + "&language=fr")).containsExactly(b);
        assertThat(search(brand, "q=" + m + "&sector=FASHION")).containsExactly(a);
        assertThat(search(brand, "q=" + m + "&maxTurnaroundDays=5")).containsExactly(a);
        assertThat(search(brand, "q=" + m + "&maxTurnaroundDays=30")).containsExactlyInAnyOrder(a, b);
        assertThat(search(brand, "q=" + m + "&minRating=4.5")).containsExactly(a);
        assertThat(search(brand, "q=" + m + "&minRating=3")).containsExactlyInAnyOrder(a, b);
        assertThat(search(brand, "q=" + m + "&skill=photoshop&language=fr")).isEmpty();
    }

    @org.springframework.beans.factory.annotation.Autowired
    private BadgeRefreshService badgeRefresh;

    private List<String> badgesOf(UUID creator) {
        return jdbc.queryForList("SELECT badge FROM creator_badges WHERE creator_id = ? ORDER BY badge", String.class, creator);
    }

    @Test
    void searchFiltersByBadge() throws Exception {
        Account brand = registerBrand("Atlas");
        UUID top = creator("PHOTOGRAPHER", 4.8, 10, true, true);
        UUID plain = creator("PHOTOGRAPHER", 4.8, 10, true, true);
        jdbc.update("INSERT INTO creator_badges (creator_id, badge) VALUES (?, 'TOP_CREATOR'), (?, 'VERIFIED')", top, plain);

        List<UUID> found = search(brand, "badge=TOP_CREATOR");
        assertThat(found).contains(top).doesNotContain(plain);
        assertThat(search(brand, "badge=VERIFIED")).contains(plain).doesNotContain(top);
        getJson("/api/v1/creators?badge=NOPE", brand.accessToken()).andExpect(status().isBadRequest());
    }

    @Test
    void refreshingBadgesStoresWhatThePolicyComputesAndDropsStaleOnes() throws Exception {
        UUID verified = creator("PHOTOGRAPHER", 4, 3, true, true);
        UUID pending = creator("PHOTOGRAPHER", 4, 3, true, false);
        // des lignes périmées : aucun historique ne justifie « Top créateur », et un profil non vérifié n'a aucun badge
        jdbc.update("INSERT INTO creator_badges (creator_id, badge) VALUES (?, 'TOP_CREATOR'), (?, 'VERIFIED')", verified, pending);

        badgeRefresh.refreshAll();

        assertThat(badgesOf(verified)).containsExactly("VERIFIED");
        assertThat(badgesOf(pending)).isEmpty();
    }

    @Test
    void theTextSearchAlsoFindsSkills() throws Exception {
        Account brand = registerBrand("Atlas");
        String word = "zx" + UUID.randomUUID().toString().substring(0, 8);
        UUID a = creator("EDITOR", 4, 3, true, true);
        skills(a, "Etalonnage " + word);

        assertThat(search(brand, "q=" + word)).containsExactly(a);
    }

    @Test
    void invalidFiltersAreRejected() throws Exception {
        Account brand = registerBrand("Atlas");
        getJson("/api/v1/creators?language=FR", brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/creators?minRating=7", brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/creators?maxTurnaroundDays=0", brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/creators?sector=NOPE", brand.accessToken()).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ favoris

    @Test
    void favoritesAreIdempotentPrivateAndOnlyForVerifiedCreators() throws Exception {
        Account brand = registerBrand("Atlas");
        Account other = registerBrand("Autre");
        UUID a = creator("PHOTOGRAPHER", 4, 3, true, true);
        UUID pending = creator("PHOTOGRAPHER", 4, 3, true, false);

        putJson("/api/v1/brands/me/favorites/" + a, brand.accessToken(), null).andExpect(status().isNoContent());
        putJson("/api/v1/brands/me/favorites/" + a, brand.accessToken(), null).andExpect(status().isNoContent());
        putJson("/api/v1/brands/me/favorites/" + pending, brand.accessToken(), null).andExpect(status().isNotFound());
        putJson("/api/v1/brands/me/favorites/" + UUID.randomUUID(), brand.accessToken(), null).andExpect(status().isNotFound());

        assertThat(ids(body(getJson("/api/v1/brands/me/favorites", brand.accessToken()).andExpect(status().isOk())).get("content")))
                .containsExactly(a);
        assertThat(body(getJson("/api/v1/brands/me/favorite-ids", brand.accessToken())).get("creatorIds")).hasSize(1);
        // privé : l'autre marque ne voit rien
        assertThat(body(getJson("/api/v1/brands/me/favorites", other.accessToken())).get("content")).isEmpty();
        // un créateur ne peut pas utiliser ces routes
        getJson("/api/v1/brands/me/favorites", creatorToken()).andExpect(status().isForbidden());

        deleteJson("/api/v1/brands/me/favorites/" + a, brand.accessToken()).andExpect(status().isNoContent());
        deleteJson("/api/v1/brands/me/favorites/" + a, brand.accessToken()).andExpect(status().isNoContent());
        assertThat(body(getJson("/api/v1/brands/me/favorites", brand.accessToken())).get("content")).isEmpty();
        // on peut le remettre après l'avoir retiré
        putJson("/api/v1/brands/me/favorites/" + a, brand.accessToken(), null).andExpect(status().isNoContent());
        assertThat(body(getJson("/api/v1/brands/me/favorite-ids", brand.accessToken())).get("creatorIds")).hasSize(1);
    }

    private String creatorToken() throws Exception {
        return registerCreator("Lina", "VIDEOGRAPHER").accessToken();
    }

    // ------------------------------------------------------------------ listes

    @Test
    void listsAreCreatedRenamedFilledAndDeletedByTheirOwnerOnly() throws Exception {
        Account brand = registerBrand("Atlas");
        Account other = registerBrand("Autre");
        UUID a = creator("PHOTOGRAPHER", 4, 3, true, true);
        UUID b = creator("VIDEOGRAPHER", 4, 3, true, true);

        String listId = body(postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", "  Shooting été  "))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Shooting été"))).get("id").asText();
        postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", "SHOOTING ÉTÉ".toLowerCase()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIST_NAME_TAKEN"));
        postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", " ")).andExpect(status().isBadRequest());
        // le même nom chez une autre marque est permis
        postJson("/api/v1/brands/me/creator-lists", other.accessToken(), Map.of("name", "Shooting été")).andExpect(status().isCreated());

        putJson("/api/v1/brands/me/creator-lists/" + listId + "/creators/" + a, brand.accessToken(), null).andExpect(status().isNoContent());
        putJson("/api/v1/brands/me/creator-lists/" + listId + "/creators/" + a, brand.accessToken(), null).andExpect(status().isNoContent());
        putJson("/api/v1/brands/me/creator-lists/" + listId + "/creators/" + b, brand.accessToken(), null).andExpect(status().isNoContent());

        JsonNode lists = body(getJson("/api/v1/brands/me/creator-lists", brand.accessToken()).andExpect(status().isOk()));
        assertThat(lists).hasSize(1);
        assertThat(lists.get(0).get("memberCount").asInt()).isEqualTo(2);
        assertThat(ids(body(getJson("/api/v1/brands/me/creator-lists/" + listId + "/creators", brand.accessToken())
                .andExpect(status().isOk())).get("content"))).containsExactlyInAnyOrder(a, b);

        // une liste d'un autre est introuvable, jamais « interdite »
        getJson("/api/v1/brands/me/creator-lists/" + listId + "/creators", other.accessToken()).andExpect(status().isNotFound());
        putJson("/api/v1/brands/me/creator-lists/" + listId, other.accessToken(), Map.of("name", "Piratée")).andExpect(status().isNotFound());
        putJson("/api/v1/brands/me/creator-lists/" + listId + "/creators/" + a, other.accessToken(), null).andExpect(status().isNotFound());
        deleteJson("/api/v1/brands/me/creator-lists/" + listId, other.accessToken()).andExpect(status().isNotFound());

        putJson("/api/v1/brands/me/creator-lists/" + listId, brand.accessToken(), Map.of("name", "Été 2027"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Été 2027")).andExpect(jsonPath("$.memberCount").value(2));
        deleteJson("/api/v1/brands/me/creator-lists/" + listId + "/creators/" + b, brand.accessToken()).andExpect(status().isNoContent());
        assertThat(body(getJson("/api/v1/brands/me/creator-lists", brand.accessToken())).get(0).get("memberCount").asInt()).isEqualTo(1);

        deleteJson("/api/v1/brands/me/creator-lists/" + listId, brand.accessToken()).andExpect(status().isNoContent());
        assertThat(body(getJson("/api/v1/brands/me/creator-lists", brand.accessToken()))).isEmpty();
        // le nom redevient disponible
        postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", "Été 2027")).andExpect(status().isCreated());
    }

    @Test
    void aBrandCannotHoldMoreThanTwentyLists() throws Exception {
        Account brand = registerBrand("Atlas");
        for (int i = 0; i < 20; i++) {
            postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", "Liste " + i)).andExpect(status().isCreated());
        }
        postJson("/api/v1/brands/me/creator-lists", brand.accessToken(), Map.of("name", "Une de trop"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("LIST_LIMIT_REACHED"));
    }

    // ------------------------------------------------------------------ récemment vus et recommandations

    @Test
    void recentlyViewedKeepsTheLatestTwentyMostRecentFirst() throws Exception {
        Account brand = registerBrand("Atlas");
        List<UUID> all = new ArrayList<>();
        for (int i = 0; i < 22; i++) {
            UUID id = creator("PHOTOGRAPHER", 4, 3, true, true);
            all.add(id);
            postJson("/api/v1/brands/me/recently-viewed/" + id, brand.accessToken(), null).andExpect(status().isNoContent());
            clock.advance(Duration.ofMinutes(1)); // l'horloge de test est figée : on la fait avancer entre deux consultations
        }
        // revoir le premier le remonte en tête (sans doublon)
        postJson("/api/v1/brands/me/recently-viewed/" + all.get(5), brand.accessToken(), null).andExpect(status().isNoContent());

        List<UUID> recent = ids(body(getJson("/api/v1/brands/me/recently-viewed", brand.accessToken()).andExpect(status().isOk())));
        assertThat(recent).hasSize(20).doesNotHaveDuplicates();
        assertThat(recent.get(0)).isEqualTo(all.get(5));
        assertThat(recent.get(1)).isEqualTo(all.get(21));
        assertThat(recent).doesNotContain(all.get(0), all.get(1));
        postJson("/api/v1/brands/me/recently-viewed/" + creator("PHOTOGRAPHER", 4, 3, true, false), brand.accessToken(), null)
                .andExpect(status().isNotFound());
    }

    @Test
    void recommendationsFollowTheTradesTheBrandAlreadyCaresAboutAndSkipFavorites() throws Exception {
        testData.clearCreators();
        Account brand = registerBrand("Atlas");
        UUID favorite = creator("PHOTOGRAPHER", 4.9, 20, true, true);
        UUID photoBest = creator("PHOTOGRAPHER", 4.8, 20, true, true);
        UUID photoOk = creator("PHOTOGRAPHER", 4.0, 5, true, true);
        UUID photoBusy = creator("PHOTOGRAPHER", 5.0, 50, false, true);
        UUID photoPending = creator("PHOTOGRAPHER", 5.0, 50, true, false);
        UUID editor = creator("EDITOR", 5.0, 50, true, true);
        UUID gone = creator("PHOTOGRAPHER", 4.9, 40, true, true);
        jdbc.update("UPDATE creators SET deleted_at = now() WHERE id = ?", gone);

        // sans historique : les mieux notés, tous métiers confondus
        assertThat(ids(body(getJson("/api/v1/brands/me/recommended-creators", brand.accessToken())
                .andExpect(status().isOk())))).startsWith(editor);

        putJson("/api/v1/brands/me/favorites/" + favorite, brand.accessToken(), null).andExpect(status().isNoContent());
        List<UUID> recommended = ids(body(getJson("/api/v1/brands/me/recommended-creators", brand.accessToken())
                .andExpect(status().isOk())));

        assertThat(recommended).containsExactly(photoBest, photoOk);
        assertThat(recommended).doesNotContain(favorite, photoBusy, photoPending, editor, gone);
    }

    @Test
    void recommendationsAreOnlyForBrands() throws Exception {
        getJson("/api/v1/brands/me/recommended-creators", creatorToken()).andExpect(status().isForbidden());
        getJson("/api/v1/brands/me/recently-viewed", creatorToken()).andExpect(status().isForbidden());
    }
}
