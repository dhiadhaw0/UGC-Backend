package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Engagement mensuel : proposé par la marque, accepté par le créateur, il crée chaque mois une réservation directe à
 * payer (séquestre habituel). Jamais de prélèvement automatique ; jamais deux réservations pour le même mois.
 */
class RetainerIT extends AbstractPaymentTest {

    @Autowired
    RetainerService retainers;

    private LocalDate utcToday() {
        return LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC));
    }

    private JsonNode propose(Account brand, UUID creatorId, LocalDate start, LocalDate end) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("creatorId", creatorId, "title", "Contenu mensuel",
                "monthlyAmount", new BigDecimal("300.00"), "startDate", start.toString(), "deliveryDays", 10));
        if (end != null) {
            body.put("endDate", end.toString());
        }
        return body(postJson("/api/v1/retainers", brand.accessToken(), body).andExpect(status().isOk()));
    }

    private JsonNode action(String id, String verb, Account who) throws Exception {
        return body(postJson("/api/v1/retainers/" + id + "/" + verb, who.accessToken(), null).andExpect(status().isOk()));
    }

    private int retainerBookings(Account brand) {
        return jdbc.queryForObject("SELECT count(*) FROM bookings WHERE source_type = 'RETAINER' AND brand_id = (SELECT id FROM brands WHERE user_id = ?)",
                Integer.class, brand.userId());
    }

    private int notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Integer.class, userId, type);
    }

    @Test
    void acceptingCreatesTheFirstBookingAndTheBrandCanPayIt() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);

        JsonNode proposed = propose(brand, creatorId, utcToday(), null);
        assertThat(proposed.get("status").asText()).isEqualTo("PROPOSED");
        assertThat(notifications(creator.userId(), "RETAINER_PROPOSED")).isEqualTo(1);
        assertThat(retainerBookings(brand)).isZero();

        JsonNode active = action(proposed.get("id").asText(), "accept", creator);

        assertThat(active.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(active.get("cycles")).hasSize(1);
        assertThat(LocalDate.parse(active.get("nextCycleOn").asText())).isEqualTo(utcToday().plusMonths(1));
        String bookingId = active.get("cycles").get(0).get("bookingId").asText();
        JsonNode booking = body(getJson("/api/v1/bookings/" + bookingId, brand.accessToken()).andExpect(status().isOk()));
        assertThat(booking.get("sourceType").asText()).isEqualTo("RETAINER");
        assertThat(booking.get("title").asText()).startsWith("Contenu mensuel · ");
        assertThat(booking.get("totalCost").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(notifications(brand.userId(), "RETAINER_CYCLE_DUE")).isEqualTo(1);
        assertThat(notifications(brand.userId(), "RETAINER_ACCEPTED")).isEqualTo(1);
        // la mensualité se paie comme toute réservation, par le séquestre habituel
        body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + bookingId + "/pay").header("Idempotency-Key", "ret-pay"),
                brand.accessToken(), null).andExpect(status().isOk()));
    }

    @Test
    void aMonthIsNeverCreatedTwiceAndTheNextOnesFollowTheCalendar() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        String id = action(propose(brand, creatorId, utcToday(), null).get("id").asText(), "accept", creator).get("id").asText();
        UUID retainerId = UUID.fromString(id);

        assertThat(retainers.generateDue(retainerId)).as("rien n'est dû avant le mois suivant").isZero();
        assertThat(retainers.dueIds(100)).doesNotContain(retainerId);

        clock.advance(Duration.ofDays(32));
        assertThat(retainers.dueIds(100)).contains(retainerId);
        assertThat(retainers.generateDue(retainerId)).isEqualTo(1);
        assertThat(retainers.generateDue(retainerId)).as("rejouer ne crée rien").isZero();
        assertThat(body(getJson("/api/v1/retainers/" + id, brand.accessToken())).get("cycles")).hasSize(2);

        clock.advance(Duration.ofDays(150)); // une longue panne : au plus trois mensualités rattrapées par passage
        assertThat(retainers.generateDue(retainerId)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM retainer_cycles WHERE retainer_id = ?", Integer.class, retainerId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT period_month) FROM retainer_cycles WHERE retainer_id = ?", Integer.class, retainerId)).isEqualTo(5);
    }

    @Test
    void theRetainerEndsAfterItsEndDateAndMakesNoMoreBookings() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        String id = action(propose(brand, creatorId, utcToday(), utcToday().plusDays(10)).get("id").asText(), "accept", creator).get("id").asText();
        UUID retainerId = UUID.fromString(id);

        clock.advance(Duration.ofDays(35));
        assertThat(retainers.generateDue(retainerId)).isZero();

        JsonNode view = body(getJson("/api/v1/retainers/" + id, brand.accessToken()));
        assertThat(view.get("status").asText()).isEqualTo("ENDED");
        assertThat(view.get("cycles")).hasSize(1);
        assertThat(view.hasNonNull("nextCycleOn")).isFalse();
        assertThat(notifications(brand.userId(), "RETAINER_ENDED")).isEqualTo(1);
    }

    @Test
    void eitherPartyCanEndAnActiveRetainerAndTheOtherIsTold() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        String id = action(propose(brand, creatorId, utcToday(), null).get("id").asText(), "accept", creator).get("id").asText();

        JsonNode ended = body(perform(MockMvcRequestBuilders.post("/api/v1/retainers/" + id + "/end"), creator.accessToken(),
                Map.of("reason", "Plus disponible")).andExpect(status().isOk()));

        assertThat(ended.get("status").asText()).isEqualTo("ENDED");
        assertThat(ended.get("endedReason").asText()).isEqualTo("Plus disponible");
        assertThat(notifications(brand.userId(), "RETAINER_ENDED")).isEqualTo(1);
        postJson("/api/v1/retainers/" + id + "/end", brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETAINER_NOT_ENDABLE"));
        clock.advance(Duration.ofDays(40));
        assertThat(retainers.generateDue(UUID.fromString(id))).isZero();
    }

    @Test
    void aCreatorCanDeclineAndABrandCanWithdrawAProposal() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);

        String declined = propose(brand, creatorId, utcToday(), null).get("id").asText();
        assertThat(action(declined, "decline", creator).get("status").asText()).isEqualTo("DECLINED");
        assertThat(notifications(brand.userId(), "RETAINER_DECLINED")).isEqualTo(1);
        postJson("/api/v1/retainers/" + declined + "/accept", creator.accessToken(), null).andExpect(status().isConflict());

        String withdrawn = propose(brand, creatorId, utcToday(), null).get("id").asText();
        assertThat(action(withdrawn, "end", brand).get("status").asText()).isEqualTo("ENDED");
        postJson("/api/v1/retainers/" + withdrawn + "/accept", creator.accessToken(), null).andExpect(status().isConflict());
        assertThat(retainerBookings(brand)).isZero();
    }

    @Test
    void accessAndInputRulesAreEnforced() throws Exception {
        Account brand = registerBrand("Acme");
        Account stranger = registerBrand("Other");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        UUID otherCreator = testData.verified("AUDIO", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        String id = propose(brand, creatorId, utcToday(), null).get("id").asText();

        getJson("/api/v1/retainers/" + id, stranger.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/retainers/" + id, accountOfCreator(otherCreator).accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/retainers/" + id + "/accept", accountOfCreator(otherCreator).accessToken(), null).andExpect(status().isNotFound());
        postJson("/api/v1/retainers/" + id + "/accept", brand.accessToken(), null).andExpect(status().isForbidden());
        postJson("/api/v1/retainers", creator.accessToken(), Map.of("creatorId", creatorId, "title", "x",
                "monthlyAmount", 10, "startDate", utcToday().toString())).andExpect(status().isForbidden());
        postJson("/api/v1/retainers", brand.accessToken(), Map.of("creatorId", creatorId, "title", "Passé",
                "monthlyAmount", 10, "startDate", utcToday().minusDays(1).toString())).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("RETAINER_START_IN_THE_PAST"));
        postJson("/api/v1/retainers", brand.accessToken(), Map.of("creatorId", creatorId, "title", "Fin",
                "monthlyAmount", 10, "startDate", utcToday().toString(), "endDate", utcToday().minusDays(1).toString()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RETAINER_END_INVALID"));
        postJson("/api/v1/retainers", brand.accessToken(), Map.of("creatorId", creatorId, "title", "Centimes",
                "monthlyAmount", new BigDecimal("10.005"), "startDate", utcToday().toString()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_PRECISION_INVALID"));
        postJson("/api/v1/retainers", brand.accessToken(), Map.of("creatorId", UUID.randomUUID(), "title", "Inconnu",
                "monthlyAmount", 10, "startDate", utcToday().toString())).andExpect(status().isNotFound());

        assertThat(body(getJson("/api/v1/retainers", brand.accessToken())).get("content")).hasSize(1);
        assertThat(body(getJson("/api/v1/retainers", creator.accessToken())).get("content")).hasSize(1);
        assertThat(body(getJson("/api/v1/retainers", stranger.accessToken())).get("content")).isEmpty();
        assertThat(body(getJson("/api/v1/retainers?status=ACTIVE", brand.accessToken())).get("content")).isEmpty();
    }

    @Test
    void aCreatorWithoutAWayToBePaidCannotAcceptUntilTheyChooseTheWallet() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Tunis", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        testData.setPayouts(creatorId, false);
        String id = propose(brand, creatorId, utcToday(), null).get("id").asText();

        postJson("/api/v1/retainers/" + id + "/accept", creator.accessToken(), null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CREATOR_NOT_PAYABLE"));
        putJson("/api/v1/creators/me/wallet/payout-mode", creator.accessToken(), Map.of("mode", "WALLET")).andExpect(status().isOk());

        assertThat(action(id, "accept", creator).get("status").asText()).isEqualTo("ACTIVE");
    }
}
