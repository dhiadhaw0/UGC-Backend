package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.event.BookingEvents;
import com.yougc.support.AbstractBookingTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Création des bookings, invitations, refus et remplacement, expiration, annulation, confirmation. */
class BookingServiceIT extends AbstractBookingTest {

    /** Les tâches planifiées traitent aussi les bookings d'autres tests : on ne regarde que ceux du scénario. */
    private List<BookingEvents.CreatorDeclinedEvent> declinedEventsOf(String bookingId) {
        return events.of(BookingEvents.CreatorDeclinedEvent.class).stream()
                .filter(e -> e.bookingId().toString().equals(bookingId)).toList();
    }

    // ------------------------------------------------------------------ création

    @Test
    void selectingATeamCreatesAPendingBookingWithInvitedMembers() throws Exception {
        Scenario s = scenario();

        JsonNode b = booking(s.brand, s.bookingId);
        assertThat(b.get("status").asText()).isEqualTo("PENDING");
        assertThat(b.get("totalCost").decimalValue()).isEqualByComparingTo("800");
        assertThat(b.get("platformFee").decimalValue()).isEqualByComparingTo("120.00"); // 15 % (platform_settings)
        assertThat(b.get("bookingMode").asText()).isEqualTo("SUGGEST");
        assertThat(b.get("shootDate").asText()).isEqualTo(today().plusDays(10).toString());
        assertThat(b.get("shootLocation").asText()).isEqualTo("Paris");
        assertThat(b.get("members")).hasSize(2);
        for (JsonNode m : b.get("members")) {
            assertThat(m.get("inviteStatus").asText()).isEqualTo("INVITED");
            assertThat(m.get("expiresAt").asText()).isNotBlank();
            assertThat(m.get("rate").decimalValue()).isPositive();
        }
        assertThat(b.get("unfilledRoles")).isEmpty();
        assertThat(events.of(BookingEvents.BookingCreatedEvent.class)).hasSize(1);
        // le brief est passé à BOOKED
        getJson("/api/v1/briefs/" + s.briefId, s.brand.accessToken()).andExpect(jsonPath("$.status").value("BOOKED"));
    }

    @Test
    void creationWritesTheFirstHistoryEntry() throws Exception {
        Scenario s = scenario();

        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fromStatus").doesNotExist())
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].reason").value("Booking created"));
    }

    @Test
    void invitationExpiresAfterTheDelayConfiguredInPlatformSettings() throws Exception {
        Scenario s = scenario();

        JsonNode m = booking(s.brand, s.bookingId).get("members").get(0);
        java.time.Instant expiresAt = java.time.Instant.parse(m.get("expiresAt").asText());

        assertThat(Duration.between(clock.instant(), expiresAt)).isCloseTo(Duration.ofHours(48), Duration.ofSeconds(1));
    }

    // ------------------------------------------------------------------ POST /bookings (idempotence)

    private Map<String, Object> bookingRequest(Scenario s, String teamId) {
        Map<String, Object> m = new HashMap<>();
        m.put("briefId", s.briefId);
        m.put("teamId", teamId);
        return m;
    }

    private String acceptedTeamId(Scenario s) throws Exception {
        for (JsonNode t : body(getJson("/api/v1/briefs/" + s.briefId + "/suggested-teams", s.brand.accessToken()))) {
            if ("ACCEPTED".equals(t.get("status").asText())) {
                return t.get("id").asText();
            }
        }
        throw new IllegalStateException("no accepted team");
    }

    @Test
    void postBookingRequiresAnIdempotencyKeyAndReplaysTheSameBooking() throws Exception {
        Scenario s = scenario();
        Map<String, Object> request = bookingRequest(s, acceptedTeamId(s));

        postJson("/api/v1/bookings", s.brand.accessToken(), request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        String key = "key-" + UUID.randomUUID();
        JsonNode first = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", key),
                s.brand.accessToken(), request).andExpect(status().isCreated()));
        JsonNode replay = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", key),
                s.brand.accessToken(), request).andExpect(status().isCreated()));

        assertThat(first.get("id").asText()).isEqualTo(s.bookingId); // la sélection avait déjà créé le booking
        assertThat(replay).isEqualTo(first);
        // un autre clé, même proposition : toujours le même booking (jamais deux bookings par proposition)
        JsonNode other = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "other-" + key),
                s.brand.accessToken(), request).andExpect(status().isCreated()));
        assertThat(other.get("id").asText()).isEqualTo(s.bookingId);
        assertThat(body(getJson("/api/v1/bookings", s.brand.accessToken())).get("totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void reusingAKeyForADifferentRequestIsRejected() throws Exception {
        Scenario s = scenario();
        String key = "key-" + UUID.randomUUID();
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", key), s.brand.accessToken(),
                bookingRequest(s, acceptedTeamId(s))).andExpect(status().isCreated());

        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", key), s.brand.accessToken(),
                bookingRequest(s, UUID.randomUUID().toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void concurrentRequestsWithTheSameKeyCreateOneBooking() throws Exception {
        testData.clearCreators();
        UUID creator = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.8);
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Social Reel", "BUILD", "STANDARD", 1500, Map.of());
        String teamId = body(postJson("/api/v1/briefs/" + briefId + "/team", brand.accessToken(), Map.of("members",
                List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER")))).andExpect(status().isOk()))
                .get("team").get("id").asText();
        // on empêche la création automatique en n'utilisant pas l'événement : on sélectionne PUIS on rejoue en parallèle
        postJson("/api/v1/briefs/" + briefId + "/suggested-teams/" + teamId + "/select", brand.accessToken(), null)
                .andExpect(status().isOk());
        Map<String, Object> request = Map.of("briefId", briefId, "teamId", teamId);
        String key = "race-" + UUID.randomUUID();

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                calls.add(() -> body(perform(MockMvcRequestBuilders.post("/api/v1/bookings").header(HttpHeaders.ACCEPT, "application/json")
                        .header("Idempotency-Key", key), brand.accessToken(), request).andExpect(status().isCreated()))
                        .get("id").asText());
            }
            List<String> ids = new ArrayList<>();
            for (Future<String> f : pool.invokeAll(calls)) {
                ids.add(f.get());
            }
            assertThat(ids).hasSize(4).containsOnly(ids.get(0));
        } finally {
            pool.shutdownNow();
        }
        assertThat(body(getJson("/api/v1/bookings", brand.accessToken())).get("totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void postBookingValidatesItsInputAndAccess() throws Exception {
        Scenario s = scenario();
        Account other = registerBrand("Other");
        Account creator = s.videographer;
        String teamId = acceptedTeamId(s);
        Map<String, Object> request = bookingRequest(s, teamId);

        // ni équipe ni proposition de campagne, ou les deux
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k1"), s.brand.accessToken(),
                Map.of("briefId", s.briefId)).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k2"), s.brand.accessToken(),
                Map.of("briefId", s.briefId, "teamId", teamId, "campaignProposalId", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k3"), s.brand.accessToken(),
                Map.of("teamId", teamId)).andExpect(status().isBadRequest());
        // seule une marque réserve ; le brief d'une autre marque est introuvable
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k4"), creator.accessToken(), request)
                .andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k5"), other.accessToken(), request)
                .andExpect(status().isNotFound());
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k6"), null, request)
                .andExpect(status().isUnauthorized());
        // une équipe inconnue
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "k7"), s.brand.accessToken(),
                bookingRequest(s, UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }

    @Test
    void aNonSelectedTeamCannotBeBooked() throws Exception {
        testData.clearCreators();
        testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.8);
        testData.verified("VIDEOGRAPHER", "PREMIUM", "Paris", 900, 4.0);
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Social Reel", "SUGGEST", "STANDARD", 2000, Map.of());
        JsonNode teams = body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()));
        assertThat(teams).hasSize(2);
        String standard = null;
        String premium = null;
        for (JsonNode t : teams) {
            if ("STANDARD".equals(t.get("budgetTier").asText())) {
                standard = t.get("id").asText();
            } else {
                premium = t.get("id").asText();
            }
        }

        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "a"), brand.accessToken(),
                Map.of("briefId", briefId, "teamId", premium))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROPOSAL_NOT_SELECTED"));

        postJson("/api/v1/briefs/" + briefId + "/suggested-teams/" + standard + "/select", brand.accessToken(), null)
                .andExpect(status().isOk());
        // le choix de STANDARD a rejeté PREMIUM
        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "b"), brand.accessToken(),
                Map.of("briefId", briefId, "teamId", premium))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROPOSAL_NOT_SELECTED"));
    }

    // ------------------------------------------------------------------ campagne

    @Test
    void aCampaignProposalBookingComposesTheTeamAtBookingTime() throws Exception {
        testData.clearCreators();
        for (Object[] c : new Object[][]{{"PHOTOGRAPHER", 400.0, 4.5}, {"VIDEOGRAPHER", 450.0, 4.5}, {"MODEL", 250.0, 4.6},
                {"MODEL", 260.0, 4.4}, {"MUA", 180.0, 4.2}, {"STYLIST", 250.0, 4.1}}) {
            testData.verified((String) c[0], "STANDARD", "Paris", (Double) c[1], (Double) c[2]);
        }
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Campaign Production", "SUGGEST", "STANDARD", 5000, Map.of("campaignSize", "M"));
        JsonNode proposals = body(getJson("/api/v1/briefs/" + briefId + "/campaign-proposals", brand.accessToken()));
        String standard = null;
        for (JsonNode p : proposals) {
            if ("STANDARD".equals(p.get("budgetTier").asText())) {
                standard = p.get("id").asText();
            }
        }
        postJson("/api/v1/briefs/" + briefId + "/campaign-proposals/" + standard + "/select", brand.accessToken(), null)
                .andExpect(status().isOk());
        // une proposition de campagne n'a pas de créateurs nommés : aucun booking tant qu'on ne le demande pas
        assertThat(body(getJson("/api/v1/bookings", brand.accessToken())).get("totalElements").asInt()).isZero();

        JsonNode booking = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "c-" + briefId),
                brand.accessToken(), Map.of("briefId", briefId, "campaignProposalId", standard)).andExpect(status().isCreated()));

        assertThat(booking.get("status").asText()).isEqualTo("PENDING");
        assertThat(booking.get("campaignProposalId").asText()).isEqualTo(standard);
        assertThat(booking.get("members")).hasSize(6); // 1 photographe, 1 vidéaste, 2 modèles, 1 MUA, 1 styliste
        assertThat(booking.get("totalCost").decimalValue()).isEqualByComparingTo("1790");
        assertThat(booking.get("totalCost").decimalValue()).isLessThanOrEqualTo(new BigDecimal("2400"));
        getJson("/api/v1/briefs/" + briefId, brand.accessToken()).andExpect(jsonPath("$.status").value("BOOKED"));
    }

    @Test
    void aCampaignBookingFailsCleanlyWhenNoCompleteTeamIsAvailable() throws Exception {
        testData.clearCreators();
        testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 400, 4.5); // il manque presque tout le monde
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Campaign Production", "SUGGEST", "STANDARD", 5000, Map.of("campaignSize", "M"));
        String proposal = body(getJson("/api/v1/briefs/" + briefId + "/campaign-proposals", brand.accessToken())).get(0).get("id").asText();
        postJson("/api/v1/briefs/" + briefId + "/campaign-proposals/" + proposal + "/select", brand.accessToken(), null)
                .andExpect(status().isOk());

        perform(MockMvcRequestBuilders.post("/api/v1/bookings").header("Idempotency-Key", "x-" + briefId), brand.accessToken(),
                Map.of("briefId", briefId, "campaignProposalId", proposal))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_TEAM_UNAVAILABLE"));

        assertThat(body(getJson("/api/v1/bookings", brand.accessToken())).get("totalElements").asInt()).isZero();
        getJson("/api/v1/briefs/" + briefId, brand.accessToken()).andExpect(jsonPath("$.status").value("MATCHED"));
    }

    // ------------------------------------------------------------------ accepter

    @Test
    void whenEveryMemberAcceptsTheMembersAcceptedEventIsPublishedOnce() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);

        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + memberIdOf(b, "VIDEOGRAPHER", s.videographerId) + "/accept",
                s.videographer.accessToken(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).isEmpty(); // un membre n'a pas encore répondu

        accept(s.audio, s.bookingId, memberIdOf(b, "AUDIO", s.audioId));

        assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).hasSize(1);
        JsonNode after = booking(s.brand, s.bookingId);
        assertThat(after.get("status").asText()).isEqualTo("PENDING"); // la confirmation attend le paiement (phase 5)
        for (JsonNode m : after.get("members")) {
            assertThat(m.get("inviteStatus").asText()).isEqualTo("ACCEPTED");
            assertThat(m.get("respondedAt").asText()).isNotBlank();
        }
    }

    @Test
    void onlyTheInvitedCreatorCanAnswerItsOwnInvitation() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);
        String videoMember = memberIdOf(b, "VIDEOGRAPHER", s.videographerId);
        String path = "/api/v1/bookings/" + s.bookingId + "/members/" + videoMember;

        // un autre créateur du booking, la marque, un inconnu
        postJson(path + "/accept", s.audio.accessToken(), null).andExpect(status().isNotFound());
        postJson(path + "/accept", s.brand.accessToken(), null).andExpect(status().isForbidden());
        postJson(path + "/accept", null, null).andExpect(status().isUnauthorized());
        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + UUID.randomUUID() + "/accept", s.videographer.accessToken(), null)
                .andExpect(status().isNotFound());
        Account outsider = accountOfCreator(testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 700, 3.0));
        postJson(path + "/decline", outsider.accessToken(), null).andExpect(status().isNotFound());

        assertThat(booking(s.brand, s.bookingId).get("members").findValuesAsText("inviteStatus")).containsOnly("INVITED");
    }

    @Test
    void anAnswerCannotBeChanged() throws Exception {
        Scenario s = scenario();
        String member = memberIdOf(booking(s.brand, s.bookingId), "VIDEOGRAPHER", s.videographerId);
        String path = "/api/v1/bookings/" + s.bookingId + "/members/" + member;
        accept(s.videographer, s.bookingId, member);

        postJson(path + "/accept", s.videographer.accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"));
        postJson(path + "/decline", s.videographer.accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"));
    }

    // ------------------------------------------------------------------ refuser et remplacer

    @Test
    void aDeclineTriggersTheSearchForAReplacementWithTheSameRoleAndTier() throws Exception {
        Scenario s = scenario();
        JsonNode before = booking(s.brand, s.bookingId);
        String declined = memberIdOf(before, "VIDEOGRAPHER", s.videographerId);

        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + declined + "/decline", s.videographer.accessToken(), null)
                .andExpect(status().isOk());

        JsonNode after = booking(s.brand, s.bookingId);
        assertThat(after.get("members")).hasSize(3);
        JsonNode old = memberOf(after, declined);
        assertThat(old.get("inviteStatus").asText()).isEqualTo("DECLINED");
        String replacementId = old.get("replacedByMemberId").asText();
        JsonNode replacement = memberOf(after, replacementId);
        assertThat(replacement.get("creatorId").asText()).isEqualTo(s.videographerSpareId.toString());
        assertThat(replacement.get("role").asText()).isEqualTo("VIDEOGRAPHER");
        assertThat(replacement.get("inviteStatus").asText()).isEqualTo("INVITED");
        assertThat(replacement.get("rate").decimalValue()).isEqualByComparingTo("450");
        // le coût suit les membres actifs : 450 (remplaçant) + 300 (son)
        assertThat(after.get("totalCost").decimalValue()).isEqualByComparingTo("750");
        assertThat(after.get("platformFee").decimalValue()).isEqualByComparingTo("112.50");
        assertThat(after.get("unfilledRoles")).isEmpty();
        assertThat(after.get("status").asText()).isEqualTo("PENDING");

        List<BookingEvents.CreatorDeclinedEvent> declinedEvents = events.of(BookingEvents.CreatorDeclinedEvent.class);
        assertThat(declinedEvents).hasSize(1);
        assertThat(declinedEvents.get(0).replacementMemberId()).isEqualTo(UUID.fromString(replacementId));
        assertThat(declinedEvents.get(0).expired()).isFalse();
        // le remplaçant voit le booking, avec son tarif
        Account replacementAccount = accountOfCreator(s.videographerSpareId);
        JsonNode seenByReplacement = booking(replacementAccount, s.bookingId);
        assertThat(memberOf(seenByReplacement, replacementId).get("rate").decimalValue()).isEqualByComparingTo("450");
    }

    @Test
    void theReplacementCanAcceptAndThenTheBookingIsReady() throws Exception {
        Scenario s = scenario();
        JsonNode before = booking(s.brand, s.bookingId);
        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + memberIdOf(before, "VIDEOGRAPHER", s.videographerId) + "/decline",
                s.videographer.accessToken(), null).andExpect(status().isOk());
        JsonNode mid = booking(s.brand, s.bookingId);
        String replacementId = memberIdOf(mid, "VIDEOGRAPHER", s.videographerSpareId);

        accept(accountOfCreator(s.videographerSpareId), s.bookingId, replacementId);
        assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).isEmpty(); // l'audio n'a pas répondu
        accept(s.audio, s.bookingId, memberIdOf(mid, "AUDIO", s.audioId));

        assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).hasSize(1);
        bookingService.confirm(UUID.fromString(s.bookingId), null);
        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void theReplacementNeverExceedsTheBriefBudgetNorReusesAnInvolvedCreator() throws Exception {
        testData.clearCreators();
        // budget du brief : 2 000 € ; l'ingénieur du son coûte 300 €, il reste donc 1 700 € pour le vidéaste
        UUID chosen = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 1700, 4.9); // tient pile dans le budget
        testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 1701, 5.0);                // 1 € de trop : jamais proposé
        UUID affordable = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.8);
        testData.verified("AUDIO", "STANDARD", "Paris", 300, 4.5);
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Video Interview", "SUGGEST", "STANDARD", 2000, Map.of());
        String teamId = null;
        for (JsonNode t : body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()))) {
            if ("STANDARD".equals(t.get("budgetTier").asText())) {
                teamId = t.get("id").asText();
            }
        }
        postJson("/api/v1/briefs/" + briefId + "/suggested-teams/" + teamId + "/select", brand.accessToken(), null).andExpect(status().isOk());
        String bookingId = body(getJson("/api/v1/bookings", brand.accessToken())).get("content").get(0).get("id").asText();
        JsonNode b = booking(brand, bookingId);
        assertThat(b.get("totalCost").decimalValue()).isEqualByComparingTo("2000"); // 1700 + 300

        postJson("/api/v1/bookings/" + bookingId + "/members/" + memberIdOf(b, "VIDEOGRAPHER", chosen) + "/decline",
                accountOfCreator(chosen).accessToken(), null).andExpect(status().isOk());

        JsonNode after = booking(brand, bookingId);
        // le 5.0 à 1 701 € est mieux noté mais dépasserait le budget (1 701 + 300 > 2 000) : on prend celui à 500 €
        String replacementId = memberOf(after, memberIdOf(b, "VIDEOGRAPHER", chosen)).get("replacedByMemberId").asText();
        JsonNode replacement = memberOf(after, replacementId);
        assertThat(replacement.get("creatorId").asText()).isEqualTo(affordable.toString());
        assertThat(after.get("totalCost").decimalValue()).isEqualByComparingTo("800").isLessThanOrEqualTo(new BigDecimal("2000"));
        // celui qui a refusé n'est jamais re-proposé
        assertThat(after.get("members").findValuesAsText("creatorId")).doesNotHaveDuplicates();
    }

    @Test
    void withoutAnyReplacementTheRoleStaysUnfilledAndTheBookingCannotBeConfirmed() throws Exception {
        testData.clearCreators();
        UUID v1 = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.8); // pas de vidéaste de rechange
        UUID a1 = testData.verified("AUDIO", "STANDARD", "Paris", 300, 4.5);
        Account brand = registerBrand("Acme");
        String briefId = submittedBrief(brand, "Video Interview", "SUGGEST", "STANDARD", 2000, Map.of());
        String teamId = body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken())).get(0).get("id").asText();
        postJson("/api/v1/briefs/" + briefId + "/suggested-teams/" + teamId + "/select", brand.accessToken(), null).andExpect(status().isOk());
        String bookingId = body(getJson("/api/v1/bookings", brand.accessToken())).get("content").get(0).get("id").asText();
        JsonNode b = booking(brand, bookingId);

        postJson("/api/v1/bookings/" + bookingId + "/members/" + memberIdOf(b, "VIDEOGRAPHER", v1) + "/decline",
                accountOfCreator(v1).accessToken(), null).andExpect(status().isOk());
        accept(accountOfCreator(a1), bookingId, memberIdOf(b, "AUDIO", a1));

        JsonNode after = booking(brand, bookingId);
        assertThat(after.get("unfilledRoles").findValuesAsText("")).isEmpty();
        assertThat(after.get("unfilledRoles").toString()).contains("VIDEOGRAPHER");
        // tous les membres encore actifs ont accepté, mais un poste est vacant : pas d'événement, pas de confirmation
        assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).isEmpty();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bookingService.confirm(UUID.fromString(bookingId), null))
                .isInstanceOf(com.yougc.exception.ConflictException.class)
                .hasMessageContaining("All members must accept");
        assertThat(events.of(BookingEvents.CreatorDeclinedEvent.class).get(0).replacementMemberId()).isNull();
    }

    // ------------------------------------------------------------------ expiration

    @Test
    void unansweredInvitationsExpireAfterFortyEightHoursAndAreReplaced() throws Exception {
        Scenario s = scenario();
        JsonNode before = booking(s.brand, s.bookingId);
        accept(s.audio, s.bookingId, memberIdOf(before, "AUDIO", s.audioId)); // seul le vidéaste ne répond pas

        clock.advance(Duration.ofHours(47));
        bookingService.expireInvites();
        assertThat(booking(s.brand, s.bookingId).get("members").findValuesAsText("inviteStatus"))
                .containsOnly("INVITED", "ACCEPTED"); // pas encore

        clock.advance(Duration.ofHours(2)); // 49 h
        assertThat(bookingService.expireInvites()).isGreaterThanOrEqualTo(1);

        JsonNode after = booking(s.brand, s.bookingId);
        JsonNode old = memberOf(after, memberIdOf(before, "VIDEOGRAPHER", s.videographerId));
        assertThat(old.get("inviteStatus").asText()).isEqualTo("EXPIRED");
        JsonNode replacement = memberOf(after, old.get("replacedByMemberId").asText());
        assertThat(replacement.get("creatorId").asText()).isEqualTo(s.videographerSpareId.toString());
        assertThat(replacement.get("inviteStatus").asText()).isEqualTo("INVITED");
        // le remplaçant repart avec un nouveau délai de 48 h
        assertThat(Duration.between(clock.instant(), java.time.Instant.parse(replacement.get("expiresAt").asText())))
                .isCloseTo(Duration.ofHours(48), Duration.ofSeconds(1));
        // le membre qui a accepté n'est pas touché
        assertThat(memberOf(after, memberIdOf(before, "AUDIO", s.audioId)).get("inviteStatus").asText()).isEqualTo("ACCEPTED");
        List<BookingEvents.CreatorDeclinedEvent> evts = declinedEventsOf(s.bookingId);
        assertThat(evts).hasSize(1);
        assertThat(evts.get(0).expired()).isTrue();
        // le job est idempotent : un second passage ne touche plus ce booking
        bookingService.expireInvites();
        assertThat(booking(s.brand, s.bookingId).get("members")).hasSize(3);
        assertThat(declinedEventsOf(s.bookingId)).hasSize(1);
    }

    @Test
    void answeringAnExpiredInvitationIsRefused() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);
        clock.advance(Duration.ofHours(49));

        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + memberIdOf(b, "VIDEOGRAPHER", s.videographerId) + "/accept",
                s.videographer.accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVITE_EXPIRED"));
    }

    @Test
    void expirationLeavesNonPendingBookingsAlone() throws Exception {
        Scenario s = scenario();
        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), Map.of("reason", "plus besoin"))
                .andExpect(status().isOk());

        clock.advance(Duration.ofHours(72));

        bookingService.expireInvites();

        assertThat(booking(s.brand, s.bookingId).get("members").findValuesAsText("inviteStatus")).containsOnly("EXPIRED");
        assertThat(booking(s.brand, s.bookingId).get("members")).hasSize(2); // aucun remplaçant pour un booking annulé
        assertThat(declinedEventsOf(s.bookingId)).isEmpty();
    }

    // ------------------------------------------------------------------ annulation

    @Test
    void theBrandCancelsAPendingBooking() throws Exception {
        Scenario s = scenario();

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), Map.of("reason", "Projet reporté"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        JsonNode b = booking(s.brand, s.bookingId);
        assertThat(b.get("members").findValuesAsText("inviteStatus")).containsOnly("EXPIRED"); // plus d'invitation valable
        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].toStatus").value("CANCELLED"))
                .andExpect(jsonPath("$[1].reason").value("Projet reporté"))
                .andExpect(jsonPath("$[1].changedBy").value(s.brand.userId().toString()));
        assertThat(events.of(BookingEvents.BookingCancelledEvent.class)).hasSize(1);
        // les créateurs ne peuvent plus répondre
        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + b.get("members").get(0).get("id").asText() + "/accept",
                s.videographer.accessToken(), null).andExpect(status().isConflict());
    }

    @Test
    void cancelWithoutAReasonBodyWorksAndACancelledBookingCannotBeCancelledAgain() throws Exception {
        Scenario s = scenario();

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk());

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"))
                .andExpect(jsonPath("$.from").value("CANCELLED"))
                .andExpect(jsonPath("$.to").value("CANCELLED"));
    }

    @Test
    void aConfirmedBookingCanStillBeCancelled() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), Map.of("reason", "Annulé"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken())
                .andExpect(jsonPath("$.length()").value(3)); // PENDING, CONFIRMED, CANCELLED
    }

    @Test
    void onlyTheOwningBrandOrAnAdminCanCancel() throws Exception {
        Scenario s = scenario();
        Account other = registerBrand("Other");
        Account admin = adminAccount();

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.videographer.accessToken(), null).andExpect(status().isForbidden());
        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", other.accessToken(), null).andExpect(status().isNotFound());
        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", null, null).andExpect(status().isUnauthorized());
        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", admin.accessToken(), Map.of("reason", "Fraude suspectée"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ confirmation et démarrage

    @Test
    void confirmationNeedsEveryMemberToHaveAccepted() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);
        accept(s.videographer, s.bookingId, memberIdOf(b, "VIDEOGRAPHER", s.videographerId));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bookingService.confirm(UUID.fromString(s.bookingId), null))
                .isInstanceOf(com.yougc.exception.ConflictException.class);

        accept(s.audio, s.bookingId, memberIdOf(b, "AUDIO", s.audioId));
        bookingService.confirm(UUID.fromString(s.bookingId), null);

        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(events.of(BookingEvents.BookingConfirmedEvent.class)).hasSize(1);
        // on ne confirme pas deux fois
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bookingService.confirm(UUID.fromString(s.bookingId), null))
                .isInstanceOf(com.yougc.exception.ConflictException.class);
    }

    @Test
    void aConfirmedBookingStartsWhenTheShootDateIsReached() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);

        bookingService.startDueBookings(); // tournage dans 10 jours : rien pour ce booking
        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CONFIRMED");

        clock.advance(Duration.ofDays(10));
        assertThat(bookingService.startDueBookings()).isGreaterThanOrEqualTo(1);

        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("IN_PROGRESS");
        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken())
                .andExpect(jsonPath("$[2].toStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[2].reason").value("Shoot date reached"))
                .andExpect(jsonPath("$[2].changedBy").doesNotExist()); // changement système
        bookingService.startDueBookings(); // idempotent
        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken()).andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void concurrentAcceptancesNeverLoseTheMembersAcceptedEvent() throws Exception {
        for (int round = 0; round < 3; round++) {
            events.clear();
            Scenario s = scenario();
            JsonNode b = booking(s.brand, s.bookingId);
            String vm = memberIdOf(b, "VIDEOGRAPHER", s.videographerId);
            String am = memberIdOf(b, "AUDIO", s.audioId);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                List<Callable<Integer>> calls = List.of(
                        () -> postJson("/api/v1/bookings/" + s.bookingId + "/members/" + vm + "/accept", s.videographer.accessToken(), null)
                                .andReturn().getResponse().getStatus(),
                        () -> postJson("/api/v1/bookings/" + s.bookingId + "/members/" + am + "/accept", s.audio.accessToken(), null)
                                .andReturn().getResponse().getStatus());
                for (Future<Integer> f : pool.invokeAll(calls)) {
                    assertThat(f.get()).isEqualTo(200);
                }
            } finally {
                pool.shutdownNow();
            }
            // le verrou du booking sérialise les deux réponses : exactement un événement « tous ont accepté »
            assertThat(events.of(BookingEvents.MembersAcceptedEvent.class)).hasSize(1);
            testData.clearCreators();
        }
    }

    // ------------------------------------------------------------------ visibilité et listes

    @Test
    void creatorsOnlySeeTheirOwnRateAndNeverTheBookingTotals() throws Exception {
        Scenario s = scenario();

        JsonNode seen = booking(s.videographer, s.bookingId);

        assertThat(seen.has("totalCost")).isFalse();
        assertThat(seen.has("platformFee")).isFalse();
        for (JsonNode m : seen.get("members")) {
            if (m.get("creatorId").asText().equals(s.videographerId.toString())) {
                assertThat(m.get("rate").decimalValue()).isEqualByComparingTo("500");
            } else {
                assertThat(m.has("rate")).as("rate of another member is hidden").isFalse();
            }
        }
        JsonNode brandView = booking(s.brand, s.bookingId);
        assertThat(brandView.get("totalCost").decimalValue()).isEqualByComparingTo("800");
    }

    @Test
    void bookingsAreInvisibleToOutsiders() throws Exception {
        Scenario s = scenario();
        Account otherBrand = registerBrand("Other");
        Account outsider = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 3.0));
        Account admin = adminAccount();

        getJson("/api/v1/bookings/" + s.bookingId, otherBrand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId, outsider.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId + "/history", outsider.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId, null).andExpect(status().isUnauthorized());
        getJson("/api/v1/bookings/" + UUID.randomUUID(), s.brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId, admin.accessToken()).andExpect(status().isOk());
    }

    @Test
    void listsAreScopedToTheCallerFilterableAndPaginated() throws Exception {
        Scenario s = scenario();
        Account otherBrand = registerBrand("Other");

        assertThat(body(getJson("/api/v1/bookings", s.brand.accessToken())).get("totalElements").asInt()).isEqualTo(1);
        assertThat(body(getJson("/api/v1/bookings", otherBrand.accessToken())).get("totalElements").asInt()).isZero();
        // un créateur voit les bookings où il est membre, sans montant
        JsonNode mine = body(getJson("/api/v1/bookings", s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("totalElements").asInt()).isEqualTo(1);
        assertThat(mine.get("content").get(0).has("totalCost")).isFalse();
        assertThat(mine.get("content").get(0).get("memberCount").asInt()).isEqualTo(2);
        // filtre par statut
        getJson("/api/v1/bookings?status=PENDING", s.brand.accessToken()).andExpect(jsonPath("$.totalElements").value(1));
        getJson("/api/v1/bookings?status=CONFIRMED", s.brand.accessToken()).andExpect(jsonPath("$.totalElements").value(0));
        getJson("/api/v1/bookings?status=NOPE", s.brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/bookings?sort=brandId", s.brand.accessToken()).andExpect(status().isBadRequest());
        // l'admin les voit tous
        assertThat(body(getJson("/api/v1/bookings?size=100", adminAccount().accessToken())).get("totalElements").asInt()).isGreaterThanOrEqualTo(1);
    }
}
