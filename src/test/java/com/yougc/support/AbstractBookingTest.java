package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.service.BookingService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Scénario de base : une marque réserve l'équipe « Video Interview » (1 vidéaste + 1 ingénieur du son).
 * Candidats de remplacement : un second vidéaste (450 €) et un second ingénieur du son (280 €).
 */
public abstract class AbstractBookingTest extends AbstractApiTest {

    @Autowired
    protected BookingService bookingService;

    /** Un membre du booking : son id d'invitation, son créateur et son compte. */
    public record Member(UUID memberId, UUID creatorId, Account account) {
    }

    /** Le scénario prêt à l'emploi. */
    public static class Scenario {
        public Account brand;
        public String briefId;
        public String bookingId;
        public UUID videographerId;
        public UUID audioId;
        public UUID videographerSpareId;
        public UUID audioSpareId;
        public Account videographer;
        public Account audio;
    }

    protected LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    @BeforeEach
    void cleanBookingSlate() {
        testData.clearCreators();
        events.clear();
    }

    protected String typeId(Account who, String name) throws Exception {
        for (JsonNode t : body(getJson("/api/v1/production-types", who.accessToken()))) {
            if (t.get("name").asText().equals(name)) {
                return t.get("id").asText();
            }
        }
        throw new IllegalStateException("production type not found: " + name);
    }

    protected String submittedBrief(Account brand, String type, String mode, String tier, int budget,
                                    Map<String, Object> extra) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("productionTypeId", typeId(brand, type));
        m.put("objective", "Objectif");
        m.put("style", "Style");
        m.put("location", "Paris");
        m.put("timelineStart", today().plusDays(10).toString());
        m.put("timelineEnd", today().plusDays(20).toString());
        m.put("budgetTier", tier);
        m.put("budgetAmount", budget);
        m.put("bookingMode", mode);
        m.putAll(extra);
        String id = body(postJson("/api/v1/briefs", brand.accessToken(), m).andExpect(status().isCreated())).get("id").asText();
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());
        return id;
    }

    /** Crée les créateurs, soumet le brief, choisit l'équipe STANDARD : le booking est créé automatiquement. */
    protected Scenario scenario() throws Exception {
        Scenario s = new Scenario();
        s.videographerId = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.8);
        s.audioId = testData.verified("AUDIO", "STANDARD", "Paris", 300, 4.5);
        s.videographerSpareId = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 450, 4.0);
        s.audioSpareId = testData.verified("AUDIO", "STANDARD", "Paris", 280, 4.0);
        s.videographer = accountOfCreator(s.videographerId);
        s.audio = accountOfCreator(s.audioId);
        s.brand = registerBrand("Acme");
        s.briefId = submittedBrief(s.brand, "Video Interview", "SUGGEST", "STANDARD", 2000, Map.of());

        JsonNode teams = body(getJson("/api/v1/briefs/" + s.briefId + "/suggested-teams", s.brand.accessToken()));
        String teamId = null;
        for (JsonNode t : teams) {
            if ("STANDARD".equals(t.get("budgetTier").asText())) {
                teamId = t.get("id").asText();
            }
        }
        postJson("/api/v1/briefs/" + s.briefId + "/suggested-teams/" + teamId + "/select", s.brand.accessToken(), null)
                .andExpect(status().isOk());
        JsonNode list = body(getJson("/api/v1/bookings", s.brand.accessToken()).andExpect(status().isOk()));
        for (JsonNode b : list.get("content")) {
            if (b.get("briefId").asText().equals(s.briefId)) {
                s.bookingId = b.get("id").asText();
            }
        }
        return s;
    }

    protected JsonNode booking(Account who, String bookingId) throws Exception {
        return body(getJson("/api/v1/bookings/" + bookingId, who.accessToken()).andExpect(status().isOk()));
    }

    /** Id d'invitation du membre actif ayant ce rôle. */
    protected String memberIdOf(JsonNode booking, String role, UUID creatorId) {
        for (JsonNode m : booking.get("members")) {
            if (m.get("role").asText().equals(role) && m.get("creatorId").asText().equals(creatorId.toString())) {
                return m.get("id").asText();
            }
        }
        throw new IllegalStateException("member not found: " + role + " " + creatorId);
    }

    protected JsonNode memberOf(JsonNode booking, String memberId) {
        for (JsonNode m : booking.get("members")) {
            if (m.get("id").asText().equals(memberId)) {
                return m;
            }
        }
        throw new IllegalStateException("member not found: " + memberId);
    }

    protected void accept(Account creator, String bookingId, String memberId) throws Exception {
        postJson("/api/v1/bookings/" + bookingId + "/members/" + memberId + "/accept", creator.accessToken(), null)
                .andExpect(status().isOk());
    }

    /** Tout le monde accepte puis le booking est confirmé (en phase 5, c'est le paiement qui le confirmera). */
    protected void acceptAllAndConfirm(Scenario s) throws Exception {
        JsonNode b = booking(s.brand, s.bookingId);
        accept(s.videographer, s.bookingId, memberIdOf(b, "VIDEOGRAPHER", s.videographerId));
        accept(s.audio, s.bookingId, memberIdOf(b, "AUDIO", s.audioId));
        bookingService.confirm(UUID.fromString(s.bookingId), null);
    }
}
