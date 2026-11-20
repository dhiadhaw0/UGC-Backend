package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Modération de contenu : signalement par les utilisateurs, décision d'un administrateur, traçabilité. */
class ModerationIT extends AbstractDeliveryTest {

    @org.junit.jupiter.api.BeforeEach
    void cleanReports() {
        jdbc.update("DELETE FROM content_reports"); // la file de modération est partagée par tous les tests du contexte
    }

    private String conversationOf(Account who) throws Exception {
        return body(getJson("/api/v1/conversations", who.accessToken()).andExpect(status().isOk())).get(0).get("id").asText();
    }

    private String say(Account who, String conversation, String text) throws Exception {
        return body(postJson("/api/v1/conversations/" + conversation + "/messages", who.accessToken(),
                Map.of("messageType", "TEXT", "content", text)).andExpect(status().isCreated())).get("id").asText();
    }

    private Map<String, Object> report(String type, String id, String reason) {
        return Map.of("targetType", type, "targetId", id, "reason", reason);
    }

    private JsonNode openReports(Account admin) throws Exception {
        return body(getJson("/api/v1/admin/reports?status=OPEN", admin.accessToken()).andExpect(status().isOk())).get("content");
    }

    private JsonNode messagesOf(Account who, String conversation) throws Exception {
        return body(getJson("/api/v1/conversations/" + conversation + "/messages?size=50", who.accessToken()).andExpect(status().isOk())).get("content");
    }

    // ------------------------------------------------------------------ signalement

    @Test
    void aParticipantReportsAMessageUnderTheRules() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand);
        String insult = say(s.videographer, conv, "Contenu abusif");
        String own = say(s.brand, conv, "Mon message");

        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", insult, "HARASSMENT")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.targetId").value(insult));
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", insult, "SPAM")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REPORTED"));
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", own, "SPAM")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("OWN_CONTENT"));
        // le message système de la conversation n'est pas signalable
        String system = messagesOf(s.brand, conv).get(messagesOf(s.brand, conv).size() - 1).get("id").asText();
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", system, "SPAM")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOT_REPORTABLE"));
        // une conversation d'autrui est introuvable : on ne peut pas y signaler (ni deviner) un message
        Account stranger = registerBrand("Intrus");
        postJson("/api/v1/reports", stranger.accessToken(), report("MESSAGE", insult, "SPAM")).andExpect(status().isNotFound());
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", UUID.randomUUID().toString(), "SPAM")).andExpect(status().isNotFound());
        postJson("/api/v1/reports", s.brand.accessToken(), Map.of("targetType", "MESSAGE", "targetId", insult)).andExpect(status().isBadRequest());
        postJson("/api/v1/reports", null, report("MESSAGE", insult, "SPAM")).andExpect(status().isUnauthorized());

        assertThat(body(getJson("/api/v1/reports/mine", s.brand.accessToken()).andExpect(status().isOk()))).hasSize(1);
    }

    // ------------------------------------------------------------------ décision

    @Test
    void anAdministratorDismissesAReport() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand);
        String msg = say(s.videographer, conv, "Message correct");
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", msg, "OTHER")).andExpect(status().isCreated());
        Account admin = adminAccount();

        JsonNode open = openReports(admin);
        assertThat(open).hasSize(1);
        assertThat(open.get(0).get("contentPreview").asText()).isEqualTo("Message correct");
        String id = open.get(0).get("id").asText();

        postJson("/api/v1/admin/reports/" + id + "/resolve", admin.accessToken(), Map.of("action", "DISMISS", "note", "RAS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISMISSED"));
        assertThat(messagesOf(s.brand, conv).get(0).get("hidden").asBoolean()).isFalse();
        assertThat(notificationTypes(s.brand)).contains("REPORT_RESOLVED");
        postJson("/api/v1/admin/reports/" + id + "/resolve", admin.accessToken(), Map.of("action", "DISMISS"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPORT_ALREADY_RESOLVED"));
        assertThat(openReports(admin)).isEmpty();
    }

    @Test
    void removingAMessageHidesItForEveryoneClosesDuplicateReportsAndIsAudited() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand);
        String msg = say(s.videographer, conv, "Message injurieux");
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", msg, "HARASSMENT")).andExpect(status().isCreated());
        postJson("/api/v1/reports", s.audio.accessToken(), report("MESSAGE", msg, "INAPPROPRIATE")).andExpect(status().isCreated());
        Account admin = adminAccount();
        JsonNode open = openReports(admin);
        assertThat(open).hasSize(2);
        String id = open.get(0).get("id").asText();

        postJson("/api/v1/admin/reports/" + id + "/resolve", admin.accessToken(), Map.of("action", "REMOVE_CONTENT"))
                .andExpect(status().isBadRequest()); // le motif est obligatoire : le propriétaire est prévenu
        postJson("/api/v1/admin/reports/" + id + "/resolve", admin.accessToken(), Map.of("action", "REMOVE_CONTENT", "note", "Propos injurieux"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIONED"));

        JsonNode hidden = messagesOf(s.brand, conv).get(0);
        assertThat(hidden.get("id").asText()).isEqualTo(msg);
        assertThat(hidden.get("hidden").asBoolean()).isTrue();
        assertThat(hidden.hasNonNull("content")).as("le contenu retiré n'est plus servi").isFalse();
        assertThat(messagesOf(s.videographer, conv).get(0).get("hidden").asBoolean()).isTrue();
        assertThat(openReports(admin)).as("les signalements en double sont clos avec la décision").isEmpty();
        assertThat(notificationTypes(s.videographer)).contains("CONTENT_REMOVED");
        assertThat(notificationTypes(s.audio)).contains("REPORT_RESOLVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'CONTENT_REMOVED' AND entity_id = ?::uuid", Long.class, id)).isEqualTo(1L);
        // le message reste en base (preuve) : suppression logique seulement
        assertThat(jdbc.queryForObject("SELECT hidden_reason FROM messages WHERE id = ?::uuid", String.class, msg)).isEqualTo("Propos injurieux");
        // un message déjà retiré ne se signale plus
        postJson("/api/v1/reports", s.brand.accessToken(), report("MESSAGE", msg, "SPAM")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REMOVED"));
    }

    @Test
    void aPortfolioItemCanBeReportedAndRemovedFromTheProfile() throws Exception {
        Account creator = registerCreator("Portfolio abusif", "PHOTOGRAPHER");
        String key = uploadBytesVia("/api/v1/creators/me/portfolio/presign", creator, "image/png", new byte[512]);
        String item = body(postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", key, "title", "Image douteuse"))
                .andExpect(status().isCreated())).get("id").asText();
        Account brand = registerBrand("Signaleur");

        postJson("/api/v1/reports", creator.accessToken(), report("PORTFOLIO_ITEM", item, "SPAM")).andExpect(status().isUnprocessableEntity());
        postJson("/api/v1/reports", brand.accessToken(), report("PORTFOLIO_ITEM", item, "ILLEGAL")).andExpect(status().isCreated());
        Account admin = adminAccount();
        JsonNode open = openReports(admin);
        assertThat(open.get(0).get("contentPreview").asText()).isEqualTo("Image douteuse");

        postJson("/api/v1/admin/reports/" + open.get(0).get("id").asText() + "/resolve", admin.accessToken(),
                Map.of("action", "REMOVE_CONTENT", "note", "Contenu illégal")).andExpect(status().isOk());

        getJson("/api/v1/creators/me", creator.accessToken()).andExpect(jsonPath("$.portfolio.length()").value(0));
        assertThat(notificationTypes(creator)).contains("CONTENT_REMOVED");
    }

    @Test
    void onlyAdministratorsHandleTheModerationQueue() throws Exception {
        Scenario s = scenario();
        getJson("/api/v1/admin/reports", s.brand.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/reports", s.videographer.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/admin/reports/" + UUID.randomUUID() + "/resolve", s.brand.accessToken(), Map.of("action", "DISMISS"))
                .andExpect(status().isForbidden());
        getJson("/api/v1/admin/reports", null).andExpect(status().isUnauthorized());
        postJson("/api/v1/admin/reports/" + UUID.randomUUID() + "/resolve", adminAccount().accessToken(), Map.of("action", "DISMISS"))
                .andExpect(status().isNotFound());
    }
}
