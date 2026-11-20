package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.event.ChatMessageSentEvent;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Messagerie REST : ouverture à la confirmation, participants, historique paginé, accusés de lecture. */
class ChatServiceIT extends AbstractDeliveryTest {

    private String conversationOf(Account who, String bookingId) throws Exception {
        JsonNode convs = body(getJson("/api/v1/conversations", who.accessToken()).andExpect(status().isOk()));
        for (JsonNode c : convs) {
            if (c.get("bookingId").asText().equals(bookingId)) {
                return c.get("id").asText();
            }
        }
        return null;
    }

    private Map<String, Object> text(String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("messageType", "TEXT");
        m.put("content", content);
        return m;
    }

    @Test
    void noConversationExistsBeforeTheConfirmation() throws Exception {
        Scenario s = scenario();
        accept(s.videographer, s.bookingId, memberIdOf(booking(s.brand, s.bookingId), "VIDEOGRAPHER", s.videographerId));

        assertThat(conversationOf(s.brand, s.bookingId)).isNull();
        assertThat(conversationOf(s.videographer, s.bookingId)).isNull();
    }

    @Test
    void confirmingTheBookingOpensAGroupConversationWithASystemMessage() throws Exception {
        Scenario s = scenario();

        acceptAllAndConfirm(s);

        for (Account who : new Account[]{s.brand, s.videographer, s.audio}) {
            String conv = conversationOf(who, s.bookingId);
            assertThat(conv).as("conversation visible to " + who.userId()).isNotNull();
            getJson("/api/v1/conversations/" + conv + "/messages", who.accessToken())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].messageType").value("SYSTEM"))
                    .andExpect(jsonPath("$.content[0].senderId").doesNotExist())
                    .andExpect(jsonPath("$.content[0].senderName").value("YouGC"));
        }
    }

    @Test
    void openingTheConversationTwiceIsHarmless() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);

        chatService().openConversation(UUID.fromString(s.bookingId));

        String conv = conversationOf(s.brand, s.bookingId);
        getJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken()).andExpect(jsonPath("$.totalElements").value(1));
        assertThat(body(getJson("/api/v1/conversations", s.brand.accessToken()))).hasSize(1);
    }

    @org.springframework.beans.factory.annotation.Autowired
    ChatService chatServiceBean;

    private ChatService chatService() {
        return chatServiceBean;
    }

    @Test
    void participantsExchangeMessagesAndTheHistoryIsPaginatedNewestFirst() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand, s.bookingId);

        postJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken(), text("Bonjour l'équipe"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderName").value("Acme"))
                .andExpect(jsonPath("$.content").value("Bonjour l'équipe"))
                .andExpect(jsonPath("$.messageType").value("TEXT"));
        postJson("/api/v1/conversations/" + conv + "/messages", s.videographer.accessToken(), text("Bonjour !"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value(s.videographer.userId().toString()))
                .andExpect(jsonPath("$.senderName").value(org.hamcrest.Matchers.startsWith("Fixture VIDEOGRAPHER")));
        String key = uploadBytesVia("/api/v1/conversations/" + conv + "/uploads/presign", s.audio, "application/pdf", new byte[4096]);
        postJson("/api/v1/conversations/" + conv + "/messages", s.audio.accessToken(), Map.of("messageType", "FILE",
                "storageKey", key, "content", "Le brief")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.scanStatus").value("CLEAN")) // antivirus désactivé dans ce profil de test
                .andExpect(jsonPath("$.fileUrl").value(org.hamcrest.Matchers.containsString(key)));

        JsonNode page0 = body(getJson("/api/v1/conversations/" + conv + "/messages?size=2&page=0", s.brand.accessToken()));
        assertThat(page0.get("totalElements").asInt()).isEqualTo(4); // 3 + le message système
        assertThat(page0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page0.get("content").get(0).get("messageType").asText()).isEqualTo("FILE"); // le plus récent d'abord
        assertThat(page0.get("content").get(1).get("content").asText()).isEqualTo("Bonjour !");
        JsonNode page1 = body(getJson("/api/v1/conversations/" + conv + "/messages?size=2&page=1", s.brand.accessToken()));
        assertThat(page1.get("content").get(0).get("content").asText()).isEqualTo("Bonjour l'équipe");
        assertThat(page1.get("content").get(1).get("messageType").asText()).isEqualTo("SYSTEM");
        assertThat(events.of(ChatMessageSentEvent.class)).hasSize(3);
    }

    @Test
    void messageContentIsValidated() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand, s.bookingId);
        String url = "/api/v1/conversations/" + conv + "/messages";

        postJson(url, s.brand.accessToken(), Map.of("messageType", "SYSTEM", "content", "faux message système"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        postJson(url, s.brand.accessToken(), text("   ")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), Map.of("messageType", "TEXT")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), Map.of("messageType", "FILE", "content", "sans fichier")).andExpect(status().isBadRequest());
        // une pièce jointe est un fichier téléversé : jamais une URL libre, jamais le fichier d'un autre
        postJson(url, s.brand.accessToken(), Map.of("messageType", "FILE", "fileUrl", "javascript:alert(1)")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), Map.of("messageType", "FILE", "storageKey", "conversations/" + conv + "/" + UUID.randomUUID() + "/x.pdf"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FOREIGN_STORAGE_KEY"));
        postJson(url, s.brand.accessToken(), Map.of("messageType", "FILE", "storageKey", "conversations/" + conv + "/" + s.brand.userId() + "/nope.pdf"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));
        postJson(url, s.brand.accessToken(), Map.of("messageType", "TEXT", "content", "hi", "storageKey", "x")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), text("x".repeat(4001))).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), Map.of("content", "pas de type")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), text("x".repeat(4000))).andExpect(status().isCreated());
    }

    @Test
    void aNonParticipantCannotReadWriteOrMarkReadAndGetsAnUndisclosing404() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand, s.bookingId);
        Account otherBrand = registerBrand("Other");
        Account outsider = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 3.0));

        for (Account who : new Account[]{otherBrand, outsider}) {
            getJson("/api/v1/conversations/" + conv + "/messages", who.accessToken()).andExpect(status().isNotFound());
            postJson("/api/v1/conversations/" + conv + "/messages", who.accessToken(), text("intrus")).andExpect(status().isNotFound());
            postJson("/api/v1/conversations/" + conv + "/read", who.accessToken(), null).andExpect(status().isNotFound());
            assertThat(body(getJson("/api/v1/conversations", who.accessToken()))).isEmpty();
        }
        getJson("/api/v1/conversations/" + conv + "/messages", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/conversations/" + UUID.randomUUID() + "/messages", s.brand.accessToken()).andExpect(status().isNotFound());
        assertThat(body(getJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken())).get("totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void aCreatorWhoDeclinedIsNotInTheConversation() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);
        postJson("/api/v1/bookings/" + s.bookingId + "/members/" + memberIdOf(b, "VIDEOGRAPHER", s.videographerId) + "/decline",
                s.videographer.accessToken(), null).andExpect(status().isOk());
        Account replacement = accountOfCreator(s.videographerSpareId);
        JsonNode mid = booking(s.brand, s.bookingId);
        accept(replacement, s.bookingId, memberIdOf(mid, "VIDEOGRAPHER", s.videographerSpareId));
        accept(s.audio, s.bookingId, memberIdOf(mid, "AUDIO", s.audioId));

        bookingService.confirm(UUID.fromString(s.bookingId), null);

        assertThat(conversationOf(s.videographer, s.bookingId)).isNull(); // a refusé
        assertThat(conversationOf(replacement, s.bookingId)).isNotNull();
        assertThat(conversationOf(s.audio, s.bookingId)).isNotNull();
    }

    @Test
    void unreadCountersAndReadReceipts() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = conversationOf(s.brand, s.bookingId);
        postJson("/api/v1/conversations/" + conv + "/messages", s.videographer.accessToken(), text("un")).andExpect(status().isCreated());
        postJson("/api/v1/conversations/" + conv + "/messages", s.videographer.accessToken(), text("deux")).andExpect(status().isCreated());
        postJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken(), text("mon message")).andExpect(status().isCreated());

        // la marque n'a pas lu : système + 2 du vidéaste (ses propres messages ne comptent pas)
        JsonNode brandView = body(getJson("/api/v1/conversations", s.brand.accessToken())).get(0);
        assertThat(brandView.get("unreadCount").asLong()).isEqualTo(3);
        assertThat(brandView.get("lastMessage").get("content").asText()).isEqualTo("mon message");
        // le vidéaste : système + message de la marque
        assertThat(body(getJson("/api/v1/conversations", s.videographer.accessToken())).get(0).get("unreadCount").asLong()).isEqualTo(2);

        postJson("/api/v1/conversations/" + conv + "/read", s.brand.accessToken(), null).andExpect(status().isNoContent());

        assertThat(body(getJson("/api/v1/conversations", s.brand.accessToken())).get(0).get("unreadCount").asLong()).isZero();
        assertThat(body(getJson("/api/v1/conversations", s.videographer.accessToken())).get(0).get("unreadCount").asLong()).isEqualTo(2);
        // un nouveau message est de nouveau non lu
        postJson("/api/v1/conversations/" + conv + "/messages", s.audio.accessToken(), text("trois")).andExpect(status().isCreated());
        assertThat(body(getJson("/api/v1/conversations", s.brand.accessToken())).get(0).get("unreadCount").asLong()).isEqualTo(1);
    }
}
