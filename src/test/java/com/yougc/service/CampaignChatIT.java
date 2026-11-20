package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chat de campagne UGC : une conversation de groupe ouverte à l'activation, réservée à la marque et aux créateurs de l'équipe. */
class CampaignChatIT extends AbstractUgcTest {

    private JsonNode conversationOf(Account who) throws Exception {
        for (JsonNode c : body(getJson("/api/v1/conversations", who.accessToken()).andExpect(status().isOk()))) {
            if (c.hasNonNull("ugcCampaignId")) {
                return c;
            }
        }
        return null;
    }

    @Test
    void activatingTheCampaignOpensAGroupConversationForTheTeam() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);

        JsonNode brandView = conversationOf(f.brand());
        assertThat(brandView).isNotNull();
        assertThat(brandView.get("ugcCampaignId").asText()).isEqualTo(f.id());
        assertThat(brandView.hasNonNull("bookingId")).isFalse();
        assertThat(brandView.get("lastMessage").get("messageType").asText()).isEqualTo("SYSTEM");
        String conv = brandView.get("id").asText();
        for (Participant p : f.participants()) {
            JsonNode view = conversationOf(p.account());
            assertThat(view).as("créateur de l'équipe").isNotNull();
            assertThat(view.get("id").asText()).isEqualTo(conv);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversation_participants WHERE conversation_id = ?::uuid", Long.class, conv))
                .isEqualTo(4L); // la marque + 3 créateurs
    }

    @Test
    void membersChatAndOutsidersCannotSeeIt() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        String conv = conversationOf(f.brand()).get("id").asText();
        String url = "/api/v1/conversations/" + conv + "/messages";

        postJson(url, f.brand().accessToken(), Map.of("messageType", "TEXT", "content", "Bienvenue dans la campagne"))
                .andExpect(status().isCreated());
        Account creator = f.participants().get(0).account();
        postJson(url, creator.accessToken(), Map.of("messageType", "TEXT", "content", "Merci !")).andExpect(status().isCreated());

        JsonNode seenByAnotherCreator = body(getJson(url, f.participants().get(1).account().accessToken()).andExpect(status().isOk())).get("content");
        assertThat(seenByAnotherCreator).hasSize(3); // le message système + les deux messages
        assertThat(conversationOf(f.participants().get(1).account()).get("unreadCount").asInt()).isEqualTo(3);
        postJson("/api/v1/conversations/" + conv + "/read", f.participants().get(1).account().accessToken(), null).andExpect(status().isNoContent());
        assertThat(conversationOf(f.participants().get(1).account()).get("unreadCount").asInt()).isZero();

        // une marque étrangère et un créateur hors équipe ne voient rien (404, pas 403 : l'existence n'est pas révélée)
        Account otherBrand = registerBrand("Autre marque");
        getJson(url, otherBrand.accessToken()).andExpect(status().isNotFound());
        postJson(url, otherBrand.accessToken(), Map.of("messageType", "TEXT", "content", "intrus")).andExpect(status().isNotFound());
        List<UUID> pool = ugcCreators(1, 100, 20_000);
        Account outsider = accountOfCreator(pool.get(pool.size() - 1));
        getJson(url, outsider.accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/conversations/" + conv + "/uploads/presign", outsider.accessToken(), Map.of("contentType", "image/png", "sizeBytes", 100))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAttachmentGoesThroughTheUploadFlowInACampaignConversation() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        String conv = conversationOf(f.brand()).get("id").asText();
        String key = uploadBytesVia("/api/v1/conversations/" + conv + "/uploads/presign", f.brand(), "application/pdf", new byte[2048]);

        postJson("/api/v1/conversations/" + conv + "/messages", f.brand().accessToken(),
                Map.of("messageType", "FILE", "content", "Le brief", "storageKey", key)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileUrl").exists());
        // le fichier d'un autre participant n'est pas utilisable
        postJson("/api/v1/conversations/" + conv + "/messages", f.participants().get(0).account().accessToken(),
                Map.of("messageType", "FILE", "storageKey", key)).andExpect(status().isForbidden());
    }

    @Test
    void theConversationIsOpenedOnlyOnce() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        long before = jdbc.queryForObject("SELECT count(*) FROM conversations WHERE ugc_campaign_id = ?::uuid", Long.class, f.id());
        assertThat(before).isEqualTo(1L);
        // un second événement d'activation (rejeu) ne crée pas de seconde conversation
        chatService.openCampaignConversation(UUID.fromString(f.id()), UUID.randomUUID(), List.of());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE ugc_campaign_id = ?::uuid", Long.class, f.id())).isEqualTo(1L);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ChatService chatService;
}
