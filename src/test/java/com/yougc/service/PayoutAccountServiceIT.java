package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Onboarding Stripe Connect des créateurs et règle « sans payouts_enabled, ni proposé ni invité ». */
class PayoutAccountServiceIT extends AbstractPaymentTest {

    @Autowired
    PlatformSettingsService settings;

    private Account registeredCreator() throws Exception {
        return registerCreator("Payout Test " + UUID.randomUUID().toString().substring(0, 6), "MODEL");
    }

    // ------------------------------------------------------------------ onboarding

    @Test
    void aCreatorStartsWithoutAPayoutAccount() throws Exception {
        Account creator = registeredCreator();

        getJson("/api/v1/creators/me/payout-account", creator.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingStatus").value("NOT_STARTED"))
                .andExpect(jsonPath("$.payoutsEnabled").value(false));
        assertThat(stripeCalls("/v1/accounts")).isEmpty();
    }

    @Test
    void startingTheOnboardingCreatesTheConnectedAccountAndReturnsAnOnboardingLink() throws Exception {
        Account creator = registeredCreator();

        JsonNode link = body(postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null).andExpect(status().isOk()));

        assertThat(link.get("url").asText()).startsWith("https://connect.stripe.com/setup/e/acct_");
        assertThat(link.get("expiresAt").asText()).isNotBlank();
        assertThat(link.get("account").get("onboardingStatus").asText()).isEqualTo("PENDING");
        assertThat(link.get("account").get("payoutsEnabled").asBoolean()).isFalse();
        // le compte retient la passerelle qui l'a ouvert (les virements repartiront par elle)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creator_payout_accounts WHERE provider = 'STRIPE'", Integer.class))
                .isPositive();
        var created = stripeCalls("/v1/accounts");
        assertThat(created).hasSize(1);
        assertThat(form(created.get(0))).containsEntry("type", "express").containsEntry("capabilities[transfers][requested]", "true")
                .containsEntry("email", creator.email());
        assertThat(created.get(0).getHeader("Idempotency-Key")).startsWith("acct-");
        assertThat(form(stripeCalls("/v1/account_links").get(0))).containsEntry("type", "account_onboarding")
                .containsKey("refresh_url").containsKey("return_url");
    }

    @Test
    void startingAgainReusesTheSameAccountAndIssuesAFreshLink() throws Exception {
        Account creator = registeredCreator();

        JsonNode first = body(postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null));
        JsonNode second = body(postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null));

        assertThat(stripeCalls("/v1/accounts")).hasSize(1); // un seul compte connecté
        assertThat(stripeCalls("/v1/account_links")).hasSize(2); // deux liens
        assertThat(second.get("url").asText()).isEqualTo(first.get("url").asText()); // même compte → même cible
    }

    @Test
    void theStatusIsRefreshedFromStripeWhenTheCreatorComesBack() throws Exception {
        Account creator = registeredCreator();
        postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null).andExpect(status().isOk());

        // par défaut le faux Stripe renvoie un compte complet
        getJson("/api/v1/creators/me/payout-account", creator.accessToken())
                .andExpect(jsonPath("$.onboardingStatus").value("COMPLETE"))
                .andExpect(jsonPath("$.payoutsEnabled").value(true))
                .andExpect(jsonPath("$.chargesEnabled").value(true))
                .andExpect(jsonPath("$.detailsSubmitted").value(true));
    }

    @Test
    void anIncompleteOrRestrictedAccountIsNotPayable() throws Exception {
        Account creator = registeredCreator();
        postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null).andExpect(status().isOk());

        WIREMOCK.stubFor(get(urlPathMatching("/v1/accounts/[^/]+")).atPriority(1).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"acct_x\",\"charges_enabled\":false,\"payouts_enabled\":false,\"details_submitted\":true}")));
        getJson("/api/v1/creators/me/payout-account", creator.accessToken())
                .andExpect(jsonPath("$.onboardingStatus").value("PENDING")).andExpect(jsonPath("$.payoutsEnabled").value(false));

        WIREMOCK.stubFor(get(urlPathMatching("/v1/accounts/[^/]+")).atPriority(1).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"acct_x\",\"charges_enabled\":false,\"payouts_enabled\":false,\"details_submitted\":true,"
                        + "\"requirements\":{\"disabled_reason\":\"rejected.fraud\"}}")));
        getJson("/api/v1/creators/me/payout-account", creator.accessToken())
                .andExpect(jsonPath("$.onboardingStatus").value("RESTRICTED"));
    }

    @Test
    void theAccountUpdatedWebhookSynchronisesTheAccount() throws Exception {
        Account creator = registeredCreator();
        postJson("/api/v1/creators/me/payout-account", creator.accessToken(), null).andExpect(status().isOk());
        String accountId = jdbc.queryForObject("SELECT a.stripe_account_id FROM creator_payout_accounts a JOIN creators c ON c.id = a.creator_id "
                + "WHERE c.user_id = ?", String.class, creator.userId());

        webhook(eventJson(newEventId(), "account.updated", "{\"id\":\"" + accountId + "\",\"charges_enabled\":true,"
                + "\"payouts_enabled\":true,\"details_submitted\":true}")).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT payouts_enabled FROM creator_payout_accounts WHERE stripe_account_id = ?", Boolean.class, accountId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT onboarding_status FROM creator_payout_accounts WHERE stripe_account_id = ?", String.class, accountId))
                .isEqualTo("COMPLETE");
        // Stripe désactive ensuite les virements : le créateur n'est plus payable
        webhook(eventJson(newEventId(), "account.updated", "{\"id\":\"" + accountId + "\",\"charges_enabled\":true,"
                + "\"payouts_enabled\":false,\"details_submitted\":true,\"requirements\":{\"disabled_reason\":\"requirements.past_due\"}}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT payouts_enabled FROM creator_payout_accounts WHERE stripe_account_id = ?", Boolean.class, accountId)).isFalse();
        assertThat(jdbc.queryForObject("SELECT onboarding_status FROM creator_payout_accounts WHERE stripe_account_id = ?", String.class, accountId))
                .isEqualTo("RESTRICTED");
    }

    @Test
    void onlyCreatorsHavePayoutAccounts() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/creators/me/payout-account", brand.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/creators/me/payout-account", brand.accessToken(), null).andExpect(status().isForbidden());
        postJson("/api/v1/creators/me/payout-account", null, null).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ créateur payable

    private String briefFor(Account brand, String mode) throws Exception {
        return submittedBrief(brand, "Social Reel", mode, "STANDARD", 1500, Map.of());
    }

    @Test
    void aCreatorWithoutPayoutsIsNeverSuggested() throws Exception {
        UUID unpayable = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 5.0); // le mieux noté
        UUID payable = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 450, 4.0);
        testData.setPayouts(unpayable, false);
        Account brand = registerBrand("Acme");

        String briefId = briefFor(brand, "SUGGEST");

        JsonNode teams = body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()));
        assertThat(teams).hasSize(1);
        assertThat(teams.get(0).get("members").get(0).get("creatorId").asText()).isEqualTo(payable.toString());
    }

    @Test
    void aCreatorWithoutAPayoutAccountAtAllIsNotSuggestedEither() throws Exception {
        UUID none = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 5.0);
        testData.removePayoutAccount(none);
        Account brand = registerBrand("Acme");

        String briefId = briefFor(brand, "SUGGEST");

        assertThat(body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()))).isEmpty();
    }

    @Test
    void aCreatorWithoutPayoutsCannotBeAddedToABuildBasketOrACuratedTeam() throws Exception {
        UUID unpayable = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 5.0);
        testData.setPayouts(unpayable, false);
        Account brand = registerBrand("Acme");
        Account admin = adminAccount();
        String build = briefFor(brand, "BUILD");
        String curated = briefFor(brand, "CURATED");
        Map<String, Object> member = Map.of("creatorId", unpayable.toString(), "role", "VIDEOGRAPHER");

        postJson("/api/v1/briefs/" + build + "/team", brand.accessToken(), Map.of("members", List.of(member)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("CREATOR_NOT_PAYABLE"));
        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", admin.accessToken(),
                Map.of("name", "Team", "members", List.of(member)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("CREATOR_NOT_PAYABLE"));
    }

    @Test
    void anInvitationIsRefusedIfACreatorLostHisPayoutsBeforeTheBookingIsCreated() throws Exception {
        testData.clearCreators();
        UUID creator = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 5.0);
        Account brand = registerBrand("Acme");
        String briefId = briefFor(brand, "SUGGEST");
        String teamId = body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken())).get(0).get("id").asText();
        testData.setPayouts(creator, false); // son compte est désactivé juste avant la réservation

        postJson("/api/v1/briefs/" + briefId + "/suggested-teams/" + teamId + "/select", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CREATOR_NOT_PAYABLE"));

        // rien n'a été réservé ni sélectionné (même transaction)
        assertThat(body(getJson("/api/v1/bookings", brand.accessToken())).get("totalElements").asInt()).isZero();
        assertThat(body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken())).get(0).get("status").asText())
                .isEqualTo("PENDING");
    }

    @Test
    void thePayoutRuleCanBeSwitchedOffByAPlatformSetting() throws Exception {
        UUID unpayable = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 5.0);
        testData.setPayouts(unpayable, false);
        Account brand = registerBrand("Acme");
        settings.update("require_payout_account", "false", null);
        try {
            String briefId = briefFor(brand, "SUGGEST");

            JsonNode teams = body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()));
            assertThat(teams.get(0).get("members").get(0).get("creatorId").asText()).isEqualTo(unpayable.toString());
        } finally {
            settings.update("require_payout_account", "true", null);
        }
    }
}
