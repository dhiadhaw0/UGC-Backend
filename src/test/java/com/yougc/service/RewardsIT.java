package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Codes promo et parrainage (F-4) : des remises de commission, jamais d'argent versé. Le taux est lu à la création du
 * paiement et gelé sur lui ; les remises ne se cumulent pas (le plus bas des taux gagne).
 */
class RewardsIT extends AbstractDeliveryTest {

    private static String code() {
        return "PROMO" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private Map<String, Object> promoBody(String code, String percent, Integer days, Integer max, boolean active) {
        Map<String, Object> m = new HashMap<>();
        m.put("code", code);
        m.put("name", "Lancement");
        m.put("commissionPercent", new BigDecimal(percent));
        m.put("durationDays", days);
        if (max != null) {
            m.put("maxRedemptions", max);
        }
        m.put("active", active);
        return m;
    }

    private JsonNode createPromo(Account admin, String code, String percent, Integer max) throws Exception {
        return body(postJson("/api/v1/admin/promo-codes", admin.accessToken(), promoBody(code, percent, 30, max, true))
                .andExpect(status().isOk()));
    }

    private JsonNode rewards(Account brand) throws Exception {
        return body(getJson("/api/v1/brands/me/rewards", brand.accessToken()).andExpect(status().isOk()));
    }

    private void setting(Account admin, String key, String value) throws Exception {
        perform(MockMvcRequestBuilders.put("/api/v1/admin/settings/" + key), admin.accessToken(), Map.of("value", value))
                .andExpect(status().isOk());
    }

    private BigDecimal feePercentOfPayment(String bookingId) {
        return jdbc.queryForObject("SELECT fee_percent FROM payments WHERE booking_id = ?", BigDecimal.class, UUID.fromString(bookingId));
    }

    @Test
    void aPromoCodeGivesAReducedRateOnceAndTheAdminManagesIt() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Promo Marque");
        String code = code();
        JsonNode created = createPromo(admin, code.toLowerCase(), "3", null);
        assertThat(created.get("code").asText()).isEqualTo(code); // normalisé en majuscules
        assertThat(created.get("redemptions").asLong()).isZero();
        postJson("/api/v1/admin/promo-codes", admin.accessToken(), promoBody(code, "3", 30, null, true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_TAKEN"));
        getJson("/api/v1/admin/promo-codes", brand.accessToken()).andExpect(status().isForbidden());

        BigDecimal standard = rewards(brand).get("standardPercent").decimalValue();
        assertThat(rewards(brand).get("appliedPercent").decimalValue()).isEqualByComparingTo(standard);

        JsonNode after = body(postJson("/api/v1/brands/me/promo-codes/redeem", brand.accessToken(), Map.of("code", " " + code.toLowerCase() + " "))
                .andExpect(status().isOk()));
        assertThat(after.get("appliedPercent").decimalValue()).isEqualByComparingTo("3");
        assertThat(after.get("grants").get(0).get("source").asText()).isEqualTo("PROMO");
        assertThat(after.get("grants").get(0).get("active").asBoolean()).isTrue();

        postJson("/api/v1/brands/me/promo-codes/redeem", brand.accessToken(), Map.of("code", code)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_ALREADY_USED"));
        postJson("/api/v1/brands/me/promo-codes/redeem", brand.accessToken(), Map.of("code", "INCONNU99")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_NOT_FOUND"));

        // modifier le code ne change pas la remise déjà accordée
        String id = created.get("id").asText();
        perform(MockMvcRequestBuilders.put("/api/v1/admin/promo-codes/" + id), admin.accessToken(), promoBody(code, "9", 30, null, false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.redemptions").value(1));
        assertThat(rewards(brand).get("appliedPercent").decimalValue()).isEqualByComparingTo("3");
        Account other = registerBrand("Promo Autre");
        postJson("/api/v1/brands/me/promo-codes/redeem", other.accessToken(), Map.of("code", code)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_NOT_AVAILABLE"));
    }

    @Test
    void limitsAndWindowsAreEnforced() throws Exception {
        Account admin = adminAccount();
        String limited = code();
        createPromo(admin, limited, "4", 1);
        Account first = registerBrand("Premier");
        Account second = registerBrand("Second");
        postJson("/api/v1/brands/me/promo-codes/redeem", first.accessToken(), Map.of("code", limited)).andExpect(status().isOk());
        postJson("/api/v1/brands/me/promo-codes/redeem", second.accessToken(), Map.of("code", limited)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_EXHAUSTED"));

        String future = code();
        Map<String, Object> notYet = promoBody(future, "4", 30, null, true);
        notYet.put("validFrom", Instant.now().plusSeconds(86_400 * 5L).toString());
        postJson("/api/v1/admin/promo-codes", admin.accessToken(), notYet).andExpect(status().isOk());
        postJson("/api/v1/brands/me/promo-codes/redeem", second.accessToken(), Map.of("code", future)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_CODE_NOT_AVAILABLE"));

        Map<String, Object> inverted = promoBody(code(), "4", 30, null, true);
        inverted.put("validFrom", Instant.now().plusSeconds(86_400).toString());
        inverted.put("validUntil", Instant.now().toString());
        postJson("/api/v1/admin/promo-codes", admin.accessToken(), inverted).andExpect(status().isUnprocessableEntity());
        postJson("/api/v1/admin/promo-codes", admin.accessToken(), promoBody(code(), "101", 30, null, true)).andExpect(status().isBadRequest());
        postJson("/api/v1/brands/me/promo-codes/redeem", admin.accessToken(), Map.of("code", limited)).andExpect(status().isForbidden());
    }

    @Test
    void thePaymentFreezesTheRateInForceWhenItIsCreated() throws Exception {
        Account admin = adminAccount();
        Scenario s = scenario();
        String code = code();
        createPromo(admin, code, "2", null);
        postJson("/api/v1/brands/me/promo-codes/redeem", s.brand.accessToken(), Map.of("code", code)).andExpect(status().isOk());

        payAndEscrow(s);

        assertThat(feePercentOfPayment(s.bookingId)).isEqualByComparingTo("2");
        // le ledger reste équilibré : seul le taux a changé
        assertThat(rewards(s.brand).get("appliedPercent").decimalValue()).isEqualByComparingTo("2");
    }

    @Test
    void aReferralRewardsBothBrandsAtTheFirstPaymentOnly() throws Exception {
        Account admin = adminAccount();
        setting(admin, "referral_reward_days", "30");
        setting(admin, "referral_reward_percent", "1.5");
        try {
            Account referrer = registerBrand("Parrain");
            JsonNode mine = rewards(referrer);
            String referralCode = mine.get("referral").get("code").asText();
            assertThat(referralCode).hasSize(8);
            assertThat(rewards(referrer).get("referral").get("code").asText()).isEqualTo(referralCode); // stable
            assertThat(mine.get("referral").get("rewardEnabled").asBoolean()).isTrue();

            Scenario s = scenario(); // la marque filleule
            postJson("/api/v1/brands/me/referral/apply", referrer.accessToken(), Map.of("code", referralCode)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("REFERRAL_OWN_CODE"));
            postJson("/api/v1/brands/me/referral/apply", s.brand.accessToken(), Map.of("code", "ZZZZZZZZ")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REFERRAL_CODE_NOT_FOUND"));
            JsonNode applied = body(postJson("/api/v1/brands/me/referral/apply", s.brand.accessToken(), Map.of("code", referralCode.toLowerCase()))
                    .andExpect(status().isOk()));
            assertThat(applied.get("referral").get("referred").asBoolean()).isTrue();
            assertThat(applied.get("grants").size()).isZero(); // rien avant le premier paiement
            postJson("/api/v1/brands/me/referral/apply", s.brand.accessToken(), Map.of("code", referralCode)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFERRAL_ALREADY_APPLIED"));

            payAndEscrow(s);

            BigDecimal standard = rewards(s.brand).get("standardPercent").decimalValue();
            JsonNode filleul = rewards(s.brand);
            JsonNode parrain = rewards(referrer);
            assertThat(filleul.get("appliedPercent").decimalValue()).isEqualByComparingTo("1.5");
            assertThat(parrain.get("appliedPercent").decimalValue()).isEqualByComparingTo("1.5");
            assertThat(parrain.get("grants").get(0).get("source").asText()).isEqualTo("REFERRAL");
            assertThat(parrain.get("referral").get("rewardedCount").asLong()).isEqualTo(1);
            assertThat(notificationTypes(referrer)).contains("REFERRAL_REWARDED");
            assertThat(notificationTypes(s.brand)).contains("REFERRAL_REWARDED");
            // le paiement déjà créé garde le taux d'AVANT la récompense (gelé à sa création)
            assertThat(feePercentOfPayment(s.bookingId)).isEqualByComparingTo(standard);

            // la récompense n'est accordée qu'une fois
            long grantsBefore = jdbc.queryForObject("SELECT count(*) FROM commission_grants WHERE source = 'REFERRAL'", Long.class);
            // un parrainage déclaré après un premier paiement est refusé
            Scenario late = escrowedScenario();
            postJson("/api/v1/brands/me/referral/apply", late.brand.accessToken(), Map.of("code", referralCode)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFERRAL_TOO_LATE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM commission_grants WHERE source = 'REFERRAL'", Long.class)).isEqualTo(grantsBefore);

            List<JsonNode> rows = new java.util.ArrayList<>();
            body(getJson("/api/v1/admin/referrals", admin.accessToken()).andExpect(status().isOk())).forEach(rows::add);
            assertThat(rows).anyMatch(r -> r.get("status").asText().equals("REWARDED"));
        } finally {
            setting(admin, "referral_reward_days", "0");
            setting(admin, "referral_reward_percent", "0");
        }
    }

    @Test
    void withoutAConfiguredRewardAReferralChangesNothing() throws Exception {
        Account referrer = registerBrand("Parrain sans prime");
        String referralCode = rewards(referrer).get("referral").get("code").asText();
        Scenario s = scenario();
        postJson("/api/v1/brands/me/referral/apply", s.brand.accessToken(), Map.of("code", referralCode)).andExpect(status().isOk());
        payAndEscrow(s);
        assertThat(rewards(referrer).get("grants").size()).isZero();
        assertThat(rewards(s.brand).get("grants").size()).isZero();
    }

    @Test
    void referralSettingsAreValidated() throws Exception {
        Account admin = adminAccount();
        String put = "/api/v1/admin/settings/";
        perform(MockMvcRequestBuilders.put(put + "referral_reward_days"), admin.accessToken(), Map.of("value", "400")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "referral_reward_days"), admin.accessToken(), Map.of("value", "1.5")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "referral_reward_percent"), admin.accessToken(), Map.of("value", "101")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "referral_reward_percent"), admin.accessToken(), Map.of("value", "abc")).andExpect(status().isBadRequest());
    }
}
