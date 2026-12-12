package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Formules d'abonnement des marques (E4) : catalogue géré par l'admin, une période payée à la fois, taux de commission de
 * la formule figé sur chaque paiement, argent versé à la plateforme (jamais à un créateur), grand livre équilibré.
 */
class SubscriptionIT extends AbstractPaymentTest {

    @Autowired
    SubscriptionService subscriptions;

    private String code() {
        return "plan-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private JsonNode plan(Account admin, String price, String percent) throws Exception {
        return body(postJson("/api/v1/admin/subscription-plans", admin.accessToken(),
                Map.of("code", code(), "name", "Pro", "monthlyPrice", new BigDecimal(price), "commissionPercent", new BigDecimal(percent)))
                .andExpect(status().isOk()));
    }

    private JsonNode subscribe(Account brand, String planId, String key) throws Exception {
        return body(perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription").header("Idempotency-Key", key),
                brand.accessToken(), Map.of("planId", planId)).andExpect(status().isOk()));
    }

    private JsonNode subscribeAndPay(Account brand, String planId, long cents) throws Exception {
        JsonNode pay = subscribe(brand, planId, "sub-" + UUID.randomUUID());
        webhook(succeeded(newEventId(), pay.get("paymentIntentId").asText(), cents)).andExpect(status().isOk());
        return pay;
    }

    private JsonNode mine(Account brand) throws Exception {
        return body(getJson("/api/v1/brands/me/subscription", brand.accessToken()).andExpect(status().isOk()));
    }

    // ------------------------------------------------------------------ catalogue

    @Test
    void theCatalogueIsManagedByTheAdminOnly() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        JsonNode created = plan(admin, "29.00", "5");
        String id = created.get("id").asText();
        assertThat(created.get("currency").asText()).isEqualTo("EUR");
        assertThat(created.get("active").asBoolean()).isTrue();

        // code déjà pris, montant trop précis, taux hors bornes, rôle non admin
        postJson("/api/v1/admin/subscription-plans", admin.accessToken(), Map.of("code", created.get("code").asText(), "name", "Dup",
                "monthlyPrice", new BigDecimal("10"), "commissionPercent", new BigDecimal("5")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_CODE_TAKEN"));
        postJson("/api/v1/admin/subscription-plans", admin.accessToken(), Map.of("code", code(), "name", "X",
                "monthlyPrice", new BigDecimal("10.005"), "commissionPercent", new BigDecimal("5")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_PRECISION_INVALID"));
        postJson("/api/v1/admin/subscription-plans", admin.accessToken(), Map.of("code", code(), "name", "X",
                "monthlyPrice", new BigDecimal("10"), "commissionPercent", new BigDecimal("101")))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/subscription-plans", brand.accessToken(), Map.of("code", code(), "name", "X",
                "monthlyPrice", new BigDecimal("10"), "commissionPercent", new BigDecimal("5"))).andExpect(status().isForbidden());
        getJson("/api/v1/admin/subscription-plans", brand.accessToken()).andExpect(status().isForbidden());

        // la marque voit la formule ; une fois désactivée, elle disparaît pour la marque mais reste dans la liste admin
        assertThat(ids(body(getJson("/api/v1/subscription-plans", brand.accessToken()).andExpect(status().isOk())))).contains(id);
        putJson("/api/v1/admin/subscription-plans/" + id, admin.accessToken(), Map.of("name", "Pro", "monthlyPrice", new BigDecimal("29.00"),
                "commissionPercent", new BigDecimal("5"), "active", false)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        assertThat(ids(body(getJson("/api/v1/subscription-plans", brand.accessToken())))).doesNotContain(id);
        assertThat(ids(body(getJson("/api/v1/admin/subscription-plans", admin.accessToken())))).contains(id);
        getJson("/api/v1/subscription-plans", registerCreator("Lina", "VIDEOGRAPHER").accessToken()).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id = ?", Integer.class, UUID.fromString(id))).isEqualTo(2);

        // une formule désactivée ne se souscrit plus
        perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription").header("Idempotency-Key", "k-off"), brand.accessToken(),
                Map.of("planId", id)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
    }

    private static java.util.List<String> ids(JsonNode array) {
        java.util.List<String> out = new java.util.ArrayList<>();
        array.forEach(n -> out.add(n.get("id").asText()));
        return out;
    }

    // ------------------------------------------------------------------ souscription et commission

    @Test
    void payingAPeriodActivatesItAndTheMoneyGoesToThePlatform() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        String planId = plan(admin, "29.00", "5").get("id").asText();
        JsonNode before = mine(brand);
        assertThat(before.has("current")).isFalse();
        assertThat(before.get("effectiveCommissionPercent").decimalValue()).isEqualByComparingTo(before.get("standardCommissionPercent").decimalValue());

        JsonNode pay = subscribe(brand, planId, "sub-1");
        assertThat(pay.get("clientSecret").asText()).isNotBlank();
        assertThat(pay.get("status").asText()).isEqualTo("PENDING");
        // même clé : même période, pas de second paiement
        assertThat(subscribe(brand, planId, "sub-1").get("subscriptionId").asText()).isEqualTo(pay.get("subscriptionId").asText());
        // une autre clé pour la même formule reprend le paiement en attente
        assertThat(subscribe(brand, planId, "sub-2").get("paymentIntentId").asText()).isEqualTo(pay.get("paymentIntentId").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM brand_subscriptions WHERE plan_id = ?", Integer.class, UUID.fromString(planId))).isEqualTo(1);
        assertThat(body(getJson("/api/v1/subscriptions/" + pay.get("subscriptionId").asText(), brand.accessToken())).get("status").asText()).isEqualTo("PENDING");

        webhook(succeeded(newEventId(), pay.get("paymentIntentId").asText(), 2_900)).andExpect(status().isOk());

        UUID paymentId = UUID.fromString(pay.get("paymentId").asText());
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("29.00");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]")))).isEmpty();

        JsonNode after = mine(brand);
        assertThat(after.get("current").get("status").asText()).isEqualTo("ACTIVE");
        assertThat(after.get("current").get("commissionPercent").decimalValue()).isEqualByComparingTo("5");
        assertThat(after.get("effectiveCommissionPercent").decimalValue()).isEqualByComparingTo("5");
        assertThat(after.get("standardCommissionPercent").decimalValue()).isNotEqualByComparingTo("5");
        assertThat(java.time.Instant.parse(after.get("current").get("periodEnd").asText()))
                .isAfter(java.time.Instant.parse(after.get("current").get("periodStart").asText()).plus(java.time.Duration.ofDays(27)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'SUBSCRIPTION_ACTIVATED'", Integer.class,
                brand.userId())).isEqualTo(1);
        // rejouer le webhook ne prolonge rien
        webhook(succeeded(newEventId(), pay.get("paymentIntentId").asText(), 2_900)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM brand_subscriptions WHERE brand_id = (SELECT id FROM brands WHERE user_id = ?) AND status = 'ACTIVE'",
                Integer.class, brand.userId())).isEqualTo(1);
        // une autre marque ne voit pas la période (404) ; l'admin la voit
        getJson("/api/v1/subscriptions/" + pay.get("subscriptionId").asText(), registerBrand("Other").accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/subscriptions/" + pay.get("subscriptionId").asText(), admin.accessToken()).andExpect(status().isOk());
    }

    @Test
    void theCommissionOfThePlanIsFrozenOnTheBookingPayment() throws Exception {
        Account admin = adminAccount();
        Scenario s = scenario();
        String planId = plan(admin, "29.00", "5").get("id").asText();
        subscribeAndPay(s.brand, planId, 2_900);
        everyoneAccepts(s);

        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();

        UUID bookingPayment = jdbc.queryForObject("SELECT id FROM payments WHERE booking_id = ? AND status <> 'FAILED'", UUID.class, UUID.fromString(s.bookingId));
        assertThat(jdbc.queryForObject("SELECT fee_percent FROM payments WHERE id = ?", BigDecimal.class, bookingPayment)).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("SELECT platform_fee FROM payments WHERE id = ?", BigDecimal.class, bookingPayment)).isEqualByComparingTo("40.00");
        // l'admin change le taux de la formule après coup : ni le paiement ni la période payée ne bougent
        putJson("/api/v1/admin/subscription-plans/" + planId, admin.accessToken(), Map.of("name", "Pro", "monthlyPrice", new BigDecimal("39.00"),
                "commissionPercent", new BigDecimal("12"), "active", true)).andExpect(status().isOk());
        webhook(succeeded(newEventId(), piId, 80_000)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT fee_percent FROM payments WHERE id = ?", BigDecimal.class, bookingPayment)).isEqualByComparingTo("5");
        assertThat(ledgerImbalance(bookingPayment)).isEqualByComparingTo("0");
        assertThat(mine(s.brand).get("current").get("commissionPercent").decimalValue()).isEqualByComparingTo("5");
        assertThat(mine(s.brand).get("current").get("price").decimalValue()).isEqualByComparingTo("29.00");
    }

    @Test
    void withoutAPlanThePaymentKeepsTheStandardCommission() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);

        pay(s, "pay-" + UUID.randomUUID());

        UUID bookingPayment = jdbc.queryForObject("SELECT id FROM payments WHERE booking_id = ? AND status <> 'FAILED'", UUID.class, UUID.fromString(s.bookingId));
        BigDecimal standard = mine(s.brand).get("standardCommissionPercent").decimalValue();
        assertThat(jdbc.queryForObject("SELECT fee_percent FROM payments WHERE id = ?", BigDecimal.class, bookingPayment)).isEqualByComparingTo(standard);
    }

    // ------------------------------------------------------------------ règles de période

    @Test
    void aBrandKeepsItsPlanForTheMonthButCanRenewTheSameOneOnceInAdvance() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        String planId = plan(admin, "29.00", "5").get("id").asText();
        String otherId = plan(admin, "49.00", "3").get("id").asText();
        subscribeAndPay(brand, planId, 2_900);
        JsonNode first = mine(brand).get("current");

        // pas de changement de formule en cours de période
        perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription").header("Idempotency-Key", "k-other"), brand.accessToken(),
                Map.of("planId", otherId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_ACTIVE"));

        // renouvellement d'avance : la nouvelle période commence à la fin de la première
        subscribeAndPay(brand, planId, 2_900);
        JsonNode view = mine(brand);
        assertThat(view.get("current").get("id").asText()).isEqualTo(first.get("id").asText());
        assertThat(view.get("next").get("periodStart").asText()).isEqualTo(first.get("periodEnd").asText());

        // un seul renouvellement d'avance
        perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription").header("Idempotency-Key", "k-again"), brand.accessToken(),
                Map.of("planId", planId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_ALREADY_RENEWED"));
    }

    @Test
    void aPendingPeriodOfAnotherPlanIsAbandoned() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        String planA = plan(admin, "29.00", "5").get("id").asText();
        String planB = plan(admin, "49.00", "3").get("id").asText();
        JsonNode a = subscribe(brand, planA, "k-a");

        JsonNode b = subscribe(brand, planB, "k-b");

        assertThat(b.get("subscriptionId").asText()).isNotEqualTo(a.get("subscriptionId").asText());
        assertThat(paymentStatus(UUID.fromString(a.get("paymentId").asText()))).isEqualTo("FAILED");
        assertThat(body(getJson("/api/v1/subscriptions/" + a.get("subscriptionId").asText(), brand.accessToken())).get("status").asText()).isEqualTo("FAILED");
        assertThat(b.get("amount").decimalValue()).isEqualByComparingTo("49.00");
    }

    @Test
    void aCanceledPaymentAbandonsThePeriod() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        JsonNode pay = subscribe(brand, plan(admin, "29.00", "5").get("id").asText(), "k-x");

        webhook(eventJson(newEventId(), "payment_intent.canceled", "{\"id\":\"" + pay.get("paymentIntentId").asText()
                + "\",\"object\":\"payment_intent\",\"status\":\"canceled\"}")).andExpect(status().isOk());

        assertThat(paymentStatus(UUID.fromString(pay.get("paymentId").asText()))).isEqualTo("FAILED");
        assertThat(body(getJson("/api/v1/subscriptions/" + pay.get("subscriptionId").asText(), brand.accessToken())).get("status").asText()).isEqualTo("FAILED");
        assertThat(mine(brand).has("current")).isFalse();
        // la marque peut recommencer
        assertThat(subscribe(brand, plan(admin, "29.00", "5").get("id").asText(), "k-y").get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void onlyABrandSubscribes() throws Exception {
        Account admin = adminAccount();
        String planId = plan(admin, "29.00", "5").get("id").asText();
        Account creator = registerCreator("Lina", "VIDEOGRAPHER");

        perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription").header("Idempotency-Key", "k"), creator.accessToken(),
                Map.of("planId", planId)).andExpect(status().isForbidden());
        getJson("/api/v1/brands/me/subscription", creator.accessToken()).andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post("/api/v1/brands/me/subscription"), registerBrand("A").accessToken(), Map.of("planId", planId))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ fin de période

    @Test
    void anExpiredPeriodGoesBackToTheStandardCommissionAndTheBrandIsWarnedOnce() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Atelier");
        subscribeAndPay(brand, plan(admin, "29.00", "5").get("id").asText(), 2_900);
        UUID brandId = jdbc.queryForObject("SELECT id FROM brands WHERE user_id = ?", UUID.class, brand.userId());

        // à deux jours de l'échéance : un seul rappel, même si le job repasse
        jdbc.update("UPDATE brand_subscriptions SET period_end = now() + interval '2 days' WHERE brand_id = ?", brandId);
        subscriptions.runMaintenance();
        subscriptions.runMaintenance();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'SUBSCRIPTION_EXPIRING'", Integer.class,
                brand.userId())).isEqualTo(1);
        assertThat(mine(brand).get("effectiveCommissionPercent").decimalValue()).isEqualByComparingTo("5");

        // la période est échue : le taux standard revient, même avant le passage du job
        jdbc.update("UPDATE brand_subscriptions SET period_start = now() - interval '31 days', period_end = now() - interval '1 hour' WHERE brand_id = ?", brandId);
        JsonNode over = mine(brand);
        assertThat(over.has("current")).isFalse();
        assertThat(over.get("effectiveCommissionPercent").decimalValue()).isEqualByComparingTo(over.get("standardCommissionPercent").decimalValue());
        assertThat(subscriptions.runMaintenance()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM brand_subscriptions WHERE brand_id = ?", String.class, brandId)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'SUBSCRIPTION_EXPIRED'", Integer.class,
                brand.userId())).isEqualTo(1);
        assertThat(subscriptions.runMaintenance()).isZero();
    }

    @Test
    void theAdminListsTheSubscriptionsByStatus() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Listed Brand");
        subscribeAndPay(brand, plan(admin, "29.00", "5").get("id").asText(), 2_900);

        JsonNode active = body(getJson("/api/v1/admin/brand-subscriptions?status=ACTIVE&size=100", admin.accessToken()).andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode row : active.get("content")) {
            found |= "Listed Brand".equals(row.get("companyName").asText()) && "ACTIVE".equals(row.get("status").asText());
        }
        assertThat(found).isTrue();
        getJson("/api/v1/admin/brand-subscriptions", brand.accessToken()).andExpect(status().isForbidden());
    }
}
