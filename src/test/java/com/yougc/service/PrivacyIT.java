package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** RGPD : droit d'accès (export), droit à l'effacement (anonymisation), refus tant qu'un engagement est en cours. */
class PrivacyIT extends AbstractUgcTest {

    @Autowired
    private PasswordEncoder encoder;

    /** Les créateurs de fixture ont un hash factice : on leur donne le mot de passe de test pour qu'ils puissent confirmer l'effacement. */
    private void withPassword(Account account) {
        jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?", encoder.encode(PASSWORD), account.userId());
    }

    private com.fasterxml.jackson.databind.JsonNode export(Account who) throws Exception {
        return body(getJson("/api/v1/me/export", who.accessToken()).andExpect(status().isOk()));
    }

    private org.springframework.test.web.servlet.ResultActions erase(Account who, String password) throws Exception {
        return postJson("/api/v1/me/erasure", who.accessToken(), Map.of("password", password));
    }

    // ------------------------------------------------------------------ export

    @Test
    void aCreatorExportsAllTheirDataIncludingScoresAndTheClearAddress() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, true);
        Participant p = f.participants().get(0);
        Participant other = f.participants().get(1);
        putJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/shipping", p.account().accessToken(),
                Map.of("address", "12 rue de la Paix, 75002 Paris")).andExpect(status().isOk());
        putJson("/api/v1/ugc/campaign-creators/" + other.campaignCreatorId() + "/shipping", other.account().accessToken(),
                Map.of("address", "99 avenue Secrète, 69000 Lyon")).andExpect(status().isOk());
        String email = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, p.account().userId());
        String otherEmail = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, other.account().userId());

        var response = getJson("/api/v1/me/export", p.account().accessToken()).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("yougc-my-data.json")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store"))).andReturn().getResponse();
        JsonNode data = json.readTree(response.getContentAsString());

        assertThat(data.get("format").asText()).isEqualTo("yougc-export-v1");
        assertThat(data.get("account").get("email").asText()).isEqualTo(email);
        assertThat(data.get("creator").get("username").asText()).startsWith("fx_");
        assertThat(data.get("ugcProfile").get("handle").asText()).startsWith("@fx");
        assertThat(data.get("ugcProfile").has("reliability_score")).isTrue(); // les scores calculés sur la personne
        assertThat(data.get("campaignParticipations")).hasSize(1);
        assertThat(data.get("campaignParticipations").get(0).get("brand_fit_score").asDouble()).isBetween(0.0, 1.0);
        assertThat(data.get("shipping")).hasSize(1);
        assertThat(data.get("shipping").get(0).get("address").asText()).isEqualTo("12 rue de la Paix, 75002 Paris"); // déchiffrée
        assertThat(data.get("notifications").size()).isPositive();
        assertThat(data.get("paymentShares")).hasSize(1);
        // jamais de secret, ni de donnée d'un autre utilisateur
        String text = response.getContentAsString();
        assertThat(text).doesNotContain("password").doesNotContain("token_hash").doesNotContain("Secrète").doesNotContain(otherEmail);
        // l'export est tracé
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'DATA_EXPORTED' AND actor_id = ?", Integer.class,
                p.account().userId())).isEqualTo(1);
    }

    @Test
    void aBrandExportsItsCampaignsAndPaymentsButNotTheCreatorsData() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, true);
        Participant p = f.participants().get(0);
        putJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/shipping", p.account().accessToken(),
                Map.of("address", "12 rue de la Paix, 75002 Paris")).andExpect(status().isOk());

        var response = getJson("/api/v1/me/export", f.brand().accessToken()).andExpect(status().isOk()).andReturn().getResponse();
        JsonNode data = json.readTree(response.getContentAsString());
        assertThat(data.get("brand").get("company_name").asText()).isEqualTo("UGC Brand");
        assertThat(data.get("campaigns")).hasSize(1);
        assertThat(data.get("payments")).hasSize(1);
        assertThat(data.get("payments").get(0).get("amount").decimalValue()).isEqualByComparingTo("300");
        assertThat(data.has("creator")).isFalse();
        assertThat(response.getContentAsString()).doesNotContain("Paix").doesNotContain("address");
    }

    @Test
    void exportIsReservedForTheOwnerOfTheAccount() throws Exception {
        getJson("/api/v1/me/export", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/me/export", adminAccount().accessToken()).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ effacement : refus

    @Test
    void erasureIsRefusedWhileCommitmentsAreOpenAndNothingChanges() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false); // campagne ACTIVE : fonds en séquestre, contenus à livrer
        Participant p = f.participants().get(0);
        withPassword(p.account());
        String email = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, p.account().userId());

        erase(p.account(), PASSWORD).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ACCOUNT_HAS_OPEN_OBLIGATIONS"))
                .andExpect(jsonPath("$.errors[?(@.code=='OPEN_CAMPAIGNS')]").exists())
                .andExpect(jsonPath("$.errors[?(@.code=='OPEN_FUNDS')]").exists());
        assertThat(jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, p.account().userId())).isEqualTo(email);
        getJson("/api/v1/me", p.account().accessToken()).andExpect(status().isOk()); // le compte fonctionne toujours

        withPassword(accountOfBrand(f));
        erase(accountOfBrand(f), PASSWORD).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[?(@.code=='OPEN_CAMPAIGNS')]").exists());
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_campaigns WHERE id = ?", String.class, UUID.fromString(f.id()))).isEqualTo("ACTIVE");
    }

    private Account accountOfBrand(FundedCampaign f) {
        return f.brand();
    }

    @Test
    void aBookingInProgressBlocksTheErasureOfItsBrand() throws Exception {
        Scenario s = escrowedScenario();
        withPassword(s.brand);
        erase(s.brand, PASSWORD).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errors[?(@.code=='OPEN_BOOKINGS')]").exists());
        withPassword(s.videographer);
        erase(s.videographer, PASSWORD).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errors[?(@.code=='OPEN_BOOKINGS')]").exists());
    }

    @Test
    void thePasswordIsRequiredAndChecked() throws Exception {
        Account brand = registerBrand("Careful");
        erase(brand, "Not-The-Password-1").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        postJson("/api/v1/me/erasure", brand.accessToken(), Map.of()).andExpect(status().isBadRequest());
        postJson("/api/v1/me/erasure", null, Map.of("password", PASSWORD)).andExpect(status().isUnauthorized());
        getJson("/api/v1/me", brand.accessToken()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, brand.userId())).isEqualTo("ACTIVE");
        erase(adminAccount(), PASSWORD).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ effacement : anonymisation

    @Test
    void aCreatorWithNoOpenCommitmentIsAnonymisedAndTheirSessionsDie() throws Exception {
        Account creator = registerCreator("Lea Martin", "UGC_CREATOR");
        UUID creatorId = creatorIdOf(creator);
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), Map.of("handle", "@lea", "platform", "TIKTOK", "avgViews", 5000,
                "engagementRate", "0.05", "pricePerVideo", "80", "audienceGeo", Map.of("FR", 0.8))).andExpect(status().isOk());
        categorize(creatorId, "Beauty");
        tag(creatorId, "TONE", "Fun");
        testData.block(creatorId, java.time.LocalDate.now().plusDays(5), java.time.LocalDate.now().plusDays(9));
        jdbc.update("INSERT INTO creator_portfolio_items (creator_id, media_url, storage_key, media_type, title) VALUES (?, 'http://x/y.png', ?, 'IMAGE', 'Mon shooting')",
                creatorId, "creators/" + creatorId + "/portfolio/" + UUID.randomUUID() + ".png");
        postJson("/api/v1/devices", creator.accessToken(), Map.of("token", "fcm-" + UUID.randomUUID(), "platform", "ANDROID")).andExpect(status().isNoContent());
        jdbc.update("INSERT INTO notifications (user_id, type, title, body) VALUES (?, 'NEW_MESSAGE', 't', 'b')", creator.userId());
        jdbc.update("INSERT INTO creator_score_history (creator_id, reliability_score, performance_score) VALUES (?, 90, 60)", creatorId);
        String oldEmail = creator.email();

        erase(creator, PASSWORD).andExpect(status().isNoContent());

        // identité effacée, compte inutilisable
        var user = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", creator.userId());
        assertThat(user.get("email")).isEqualTo("deleted-" + creator.userId() + "@deleted.invalid");
        assertThat(user.get("first_name")).isNull();
        assertThat(user.get("last_name")).isNull();
        assertThat(user.get("phone")).isNull();
        assertThat(user.get("status")).isEqualTo("DELETED");
        assertThat(user.get("deleted_at")).isNotNull();
        assertThat(user.get("password_hash").toString()).startsWith("$2").doesNotContain(PASSWORD);
        var profile = jdbc.queryForMap("SELECT * FROM creators WHERE id = ?", creatorId);
        assertThat(profile.get("display_name")).isEqualTo("Créateur supprimé");
        assertThat(profile.get("username").toString()).startsWith("deleted_");
        assertThat(profile.get("bio")).isNull();
        assertThat(profile.get("location")).isNull();
        assertThat(profile.get("is_available")).isEqualTo(false);
        assertThat(jdbc.queryForObject("SELECT handle FROM ugc_creator_profiles WHERE creator_id = ?", String.class, creatorId)).isEqualTo("deleted");
        assertThat(jdbc.queryForObject("SELECT audience_geo::text FROM ugc_creator_profiles WHERE creator_id = ?", String.class, creatorId)).isEqualTo("{}");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creator_portfolio_items WHERE creator_id = ? AND deleted_at IS NULL", Integer.class, creatorId)).isZero();
        assertThat(jdbc.queryForObject("SELECT title FROM creator_portfolio_items WHERE creator_id = ?", String.class, creatorId)).isNull();
        for (String table : new String[]{"creator_availability", "creator_category_mapping", "creator_tag_mapping", "creator_score_history"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE creator_id = ?", Integer.class, creatorId)).as(table).isZero();
        }
        for (String table : new String[]{"notifications", "device_tokens", "refresh_tokens", "login_events", "notification_preferences"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, creator.userId())).as(table).isZero();
        }

        // le jeton d'accès encore valide est refusé tout de suite, la reconnexion et le rafraîchissement aussi
        getJson("/api/v1/me", creator.accessToken()).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", null, Map.of("email", oldEmail, "password", PASSWORD)).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", creator.refreshToken())).andExpect(status().isUnauthorized());
        // l'ancienne adresse e-mail est libre : la personne peut se réinscrire
        postJson("/api/v1/auth/register", null, Map.of("email", oldEmail, "password", PASSWORD, "userType", "CREATOR", "firstName", "Lea",
                "lastName", "Martin", "displayName", "Lea Again", "primaryRole", "UGC_CREATOR")).andExpect(status().isCreated());
        // la suppression est tracée (le journal garde l'identifiant, qui ne désigne plus personne)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'ACCOUNT_ERASED' AND actor_id = ?", Integer.class,
                creator.userId())).isEqualTo(1);
    }

    @Test
    void erasedMessagesLoseTheirContentButTheConversationSurvives() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conversationId = null;
        for (JsonNode c : body(getJson("/api/v1/conversations", s.brand.accessToken()))) {
            conversationId = c.get("id").asText();
        }
        postJson("/api/v1/conversations/" + conversationId + "/messages", s.videographer.accessToken(),
                Map.of("messageType", "TEXT", "content", "Mon numéro : 06 12 34 56 78")).andExpect(status().isCreated());
        postJson("/api/v1/conversations/" + conversationId + "/messages", s.brand.accessToken(),
                Map.of("messageType", "TEXT", "content", "Bien reçu")).andExpect(status().isCreated());
        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk()); // plus d'engagement
        withPassword(s.videographer);

        erase(s.videographer, PASSWORD).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages WHERE sender_id = ? AND content IS NOT NULL", Integer.class, s.videographer.userId())).isZero();
        JsonNode history = body(getJson("/api/v1/conversations/" + conversationId + "/messages?size=50", s.brand.accessToken()).andExpect(status().isOk()));
        String all = history.toString();
        assertThat(all).doesNotContain("06 12 34 56 78").contains("Bien reçu").contains("Créateur supprimé");
    }

    @Test
    void ledgerPaymentsAndTheCampaignHistoryOutliveTheCreatorsErasure() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        for (Participant p : f.participants()) {
            approveContent(f.brand(), deliver(p, "FINAL")).andExpect(status().isOk());
        }
        assertThat(campaignStatus(f.id())).isEqualTo("COMPLETED");
        BigDecimal creatorTotal = ledgerBalance(paymentId, "CREATOR");
        Participant leaving = f.participants().get(0);
        withPassword(leaving.account());

        erase(leaving.account(), PASSWORD).andExpect(status().isNoContent());

        // l'argent reste traçable et équilibré
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo(creatorTotal);
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE creator_id = ? AND status = 'RELEASED'", Integer.class, leaving.creatorId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT stripe_account_id FROM creator_payout_accounts WHERE creator_id = ?", String.class, leaving.creatorId())).isNotNull();
        // la marque voit toujours sa campagne, avec un créateur anonyme
        JsonNode creators = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/creators?size=10", f.brand().accessToken()));
        assertThat(creators.toString()).contains("Créateur supprimé");
        assertThat(creators.get("content")).hasSize(3);
        getJson("/api/v1/ugc/campaigns/" + f.id() + "/insights", f.brand().accessToken()).andExpect(status().isOk());
    }

    @Test
    void aBrandWithOnlyADraftCampaignCanLeaveAndTheDraftIsCancelled() throws Exception {
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Leaving Brand");
        String id = createCampaign(brand, 3, 400, false);
        withPassword(brand);

        erase(brand, PASSWORD).andExpect(status().isNoContent());

        assertThat(campaignStatus(id)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT company_name FROM brands WHERE user_id = ?", String.class, brand.userId())).isEqualTo("Compte supprimé");
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, brand.userId())).isEqualTo("DELETED");
        getJson("/api/v1/ugc/campaigns/" + id, brand.accessToken()).andExpect(status().isUnauthorized());
    }

    @Test
    void anErasedAccountCannotBeErasedTwice() throws Exception {
        Account brand = registerBrand("Twice");
        erase(brand, PASSWORD).andExpect(status().isNoContent());
        erase(brand, PASSWORD).andExpect(status().isUnauthorized()); // le jeton est révoqué
    }
}
