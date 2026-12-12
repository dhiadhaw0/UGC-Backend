package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Support : tickets, fil de messages avec l'équipe, médiation, droits d'accès. */
class SupportIT extends AbstractDeliveryTest {

    private static Map<String, Object> ticket(String category, String subject, String bookingId) {
        Map<String, Object> m = new HashMap<>();
        m.put("category", category);
        m.put("subject", subject);
        m.put("body", "Bonjour, j'ai un souci.");
        if (bookingId != null) {
            m.put("bookingId", bookingId);
        }
        return m;
    }

    @Test
    void conversationWithTheTeamFollowsTheTurnOfSpeech() throws Exception {
        Account brand = registerBrand("Support A");
        Account stranger = registerBrand("Support B");
        Account admin = adminAccount();

        JsonNode opened = body(postJson("/api/v1/support/tickets", brand.accessToken(), ticket("PAYMENT", "Paiement bloqué", null))
                .andExpect(status().isCreated()));
        String id = opened.get("ticket").get("id").asText();
        assertThat(opened.get("ticket").get("status").asText()).isEqualTo("OPEN");
        assertThat(opened.get("messages").size()).isEqualTo(1);
        assertThat(opened.get("ticket").has("requesterEmail")).isFalse(); // l'e-mail n'est montré qu'à l'équipe

        // un tiers ne voit pas le ticket, il n'en révèle même pas l'existence
        getJson("/api/v1/support/tickets/" + id, stranger.accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/support/tickets/" + id + "/messages", stranger.accessToken(), Map.of("body", "intrus"))
                .andExpect(status().isNotFound());

        // la file de l'équipe montre le demandeur
        JsonNode inbox = body(getJson("/api/v1/admin/support/tickets?status=OPEN&size=100", admin.accessToken()).andExpect(status().isOk()));
        JsonNode mine = null;
        for (JsonNode t : inbox.get("content")) {
            if (t.get("id").asText().equals(id)) {
                mine = t;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("requesterEmail").asText()).contains("@");
        getJson("/api/v1/admin/support/tickets", brand.accessToken()).andExpect(status().isForbidden());

        // l'équipe répond : à l'utilisateur de reprendre la parole, et il est prévenu
        JsonNode answered = body(postJson("/api/v1/support/tickets/" + id + "/messages", admin.accessToken(),
                Map.of("body", "Nous regardons.")).andExpect(status().isOk()));
        assertThat(answered.get("ticket").get("status").asText()).isEqualTo("ANSWERED");
        assertThat(answered.get("messages").get(1).get("staff").asBoolean()).isTrue();
        assertThat(answered.get("messages").get(1).get("mine").asBoolean()).isTrue(); // vu par l'admin lui-même
        assertThat(notificationTypes(brand)).contains("SUPPORT_REPLY");

        JsonNode asBrand = body(getJson("/api/v1/support/tickets/" + id, brand.accessToken()));
        assertThat(asBrand.get("messages").get(1).get("mine").asBoolean()).isFalse();
        assertThat(asBrand.get("messages").get(1).get("staff").asBoolean()).isTrue();

        JsonNode reopenedTurn = body(postJson("/api/v1/support/tickets/" + id + "/messages", brand.accessToken(),
                Map.of("body", "Merci !")).andExpect(status().isOk()));
        assertThat(reopenedTurn.get("ticket").get("status").asText()).isEqualTo("OPEN");
        assertThat(notificationTypes(admin)).doesNotContain("SUPPORT_REPLY"); // pas de notification vers l'équipe

        postJson("/api/v1/support/tickets/" + id + "/messages", brand.accessToken(), Map.of("body", " ")).andExpect(status().isBadRequest());
    }

    @Test
    void closingBlocksReplyAndOnlyTheRequesterReopens() throws Exception {
        Account brand = registerBrand("Support C");
        Account admin = adminAccount();
        String id = body(postJson("/api/v1/support/tickets", brand.accessToken(), ticket("GENERAL", "Question", null))
                .andExpect(status().isCreated())).get("ticket").get("id").asText();

        postJson("/api/v1/support/tickets/" + id + "/close", brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("CLOSED")).andExpect(jsonPath("$.canReply").value(false))
                .andExpect(jsonPath("$.canReopen").value(true));
        postJson("/api/v1/support/tickets/" + id + "/messages", admin.accessToken(), Map.of("body", "tard"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUPPORT_TICKET_CLOSED"));
        postJson("/api/v1/support/tickets/" + id + "/messages", brand.accessToken(), Map.of("body", "encore"))
                .andExpect(status().isConflict());

        postJson("/api/v1/support/tickets/" + id + "/reopen", admin.accessToken(), null).andExpect(status().isForbidden());
        postJson("/api/v1/support/tickets/" + id + "/reopen", brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("OPEN"));

        postJson("/api/v1/support/tickets/" + id + "/close", admin.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("CLOSED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'SUPPORT_TICKET_CLOSED' AND entity_id = ?::uuid",
                Long.class, id)).isEqualTo(1L);
    }

    @Test
    void mediationNeedsABookingTheRequesterBelongsTo() throws Exception {
        Scenario s = scenario();
        Account stranger = registerBrand("Support D");

        postJson("/api/v1/support/tickets", s.brand.accessToken(), ticket("MEDIATION", "Désaccord", null))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MEDIATION_NEEDS_BOOKING"));
        postJson("/api/v1/support/tickets", stranger.accessToken(), ticket("MEDIATION", "Désaccord", s.bookingId))
                .andExpect(status().isNotFound());

        JsonNode created = body(postJson("/api/v1/support/tickets", s.videographer.accessToken(),
                ticket("MEDIATION", "Désaccord", s.bookingId)).andExpect(status().isCreated()));
        assertThat(created.get("ticket").get("bookingId").asText()).isEqualTo(s.bookingId);
        postJson("/api/v1/support/tickets", s.videographer.accessToken(), ticket("MEDIATION", "Encore", s.bookingId))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIATION_ALREADY_OPEN"));
        // la marque, elle, peut aussi demander une médiation sur la même réservation
        postJson("/api/v1/support/tickets", s.brand.accessToken(), ticket("MEDIATION", "Côté marque", s.bookingId))
                .andExpect(status().isCreated());
    }

    @Test
    void limitsAndRoles() throws Exception {
        Account brand = registerBrand("Support E");
        Account admin = adminAccount();
        postJson("/api/v1/support/tickets", admin.accessToken(), ticket("GENERAL", "x", null)).andExpect(status().isForbidden());
        postJson("/api/v1/support/tickets", null, ticket("GENERAL", "x", null)).andExpect(status().isUnauthorized());
        postJson("/api/v1/support/tickets", brand.accessToken(), ticket("GENERAL", " ", null)).andExpect(status().isBadRequest());

        for (int i = 0; i < 5; i++) {
            postJson("/api/v1/support/tickets", brand.accessToken(), ticket("GENERAL", "Sujet " + i, null)).andExpect(status().isCreated());
        }
        postJson("/api/v1/support/tickets", brand.accessToken(), ticket("GENERAL", "Trop", null))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SUPPORT_TICKET_LIMIT_REACHED"));
        JsonNode list = body(getJson("/api/v1/support/tickets", brand.accessToken()).andExpect(status().isOk()));
        assertThat(list.get("totalElements").asLong()).isEqualTo(5);
        getJson("/api/v1/support/tickets?sort=requesterId,asc", brand.accessToken()).andExpect(status().isBadRequest());
    }
}
