package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.dto.ChatDtos.ChatEventView;
import com.yougc.support.AbstractBookingTest;
import com.yougc.support.StompTestClient;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** WebSocket STOMP : envoi, réception en temps réel, accusés de lecture, refus des non-participants. */
class ChatWebSocketIT extends AbstractBookingTest {

    private Scenario confirmed;
    private String conversationId;

    private void givenAConfirmedBooking() throws Exception {
        confirmed = scenario();
        acceptAllAndConfirm(confirmed);
        for (JsonNode c : body(getJson("/api/v1/conversations", confirmed.brand.accessToken()))) {
            conversationId = c.get("id").asText();
        }
    }

    private StompTestClient client(String token) throws Exception {
        return new StompTestClient(json).connect(port, token);
    }

    private ChatEventView next(BlockingQueue<ChatEventView> queue) throws InterruptedException {
        return queue.poll(10, TimeUnit.SECONDS);
    }

    @Test
    void aParticipantSendsAndTheOthersReceiveInRealTime() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient brand = client(confirmed.brand.accessToken());
             StompTestClient videographer = client(confirmed.videographer.accessToken());
             StompTestClient audio = client(confirmed.audio.accessToken())) {
            String topic = "/topic/conversations/" + conversationId;
            BlockingQueue<ChatEventView> brandInbox = brand.subscribe(topic, ChatEventView.class);
            BlockingQueue<ChatEventView> audioInbox = audio.subscribe(topic, ChatEventView.class);
            BlockingQueue<ChatEventView> senderInbox = videographer.subscribe(topic, ChatEventView.class);
            Thread.sleep(500); // laisse les abonnements s'établir

            videographer.send("/app/chat.send", Map.of("conversationId", conversationId, "messageType", "TEXT",
                    "content", "Salut depuis le WebSocket"));

            for (BlockingQueue<ChatEventView> inbox : java.util.List.of(brandInbox, audioInbox, senderInbox)) {
                ChatEventView event = next(inbox);
                assertThat(event).isNotNull();
                assertThat(event.type()).isEqualTo(ChatEventView.Type.MESSAGE);
                assertThat(event.conversationId().toString()).isEqualTo(conversationId);
                assertThat(event.message().content()).isEqualTo("Salut depuis le WebSocket");
                assertThat(event.message().senderId()).isEqualTo(confirmed.videographer.userId());
                assertThat(event.message().senderName()).startsWith("Fixture VIDEOGRAPHER");
            }
            // le message est aussi dans l'historique en base
            JsonNode history = body(getJson("/api/v1/conversations/" + conversationId + "/messages", confirmed.brand.accessToken()));
            assertThat(history.get("content").get(0).get("content").asText()).isEqualTo("Salut depuis le WebSocket");
        }
    }

    @Test
    void aMessageSentByRestIsAlsoPushedToWebSocketSubscribers() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient audio = client(confirmed.audio.accessToken())) {
            BlockingQueue<ChatEventView> inbox = audio.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);

            postJson("/api/v1/conversations/" + conversationId + "/messages", confirmed.brand.accessToken(),
                    Map.of("messageType", "TEXT", "content", "Envoyé en REST")).andExpect(status().isCreated());

            ChatEventView event = next(inbox);
            assertThat(event).isNotNull();
            assertThat(event.message().content()).isEqualTo("Envoyé en REST");
            assertThat(event.message().senderName()).isEqualTo("Acme");
        }
    }

    @Test
    void readReceiptsAreBroadcast() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient brand = client(confirmed.brand.accessToken())) {
            BlockingQueue<ChatEventView> inbox = brand.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);

            postJson("/api/v1/conversations/" + conversationId + "/read", confirmed.audio.accessToken(), null)
                    .andExpect(status().isNoContent());

            ChatEventView event = next(inbox);
            assertThat(event).isNotNull();
            assertThat(event.type()).isEqualTo(ChatEventView.Type.READ);
            assertThat(event.userId()).isEqualTo(confirmed.audio.userId());
            assertThat(event.message()).isNull();
        }
    }

    @Test
    void aNonParticipantIsRefusedWhenSubscribing() throws Exception {
        givenAConfirmedBooking();
        Account outsider = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 3.0));
        try (StompTestClient intruder = client(outsider.accessToken())) {
            intruder.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);

            String error = intruder.nextError(10);

            assertThat(error).isNotNull();
            assertThat(error).containsIgnoringCase("participant");
        }
    }

    @Test
    void aNonParticipantCannotInjectMessagesAndGetsAnErrorOnItsOwnQueue() throws Exception {
        givenAConfirmedBooking();
        Account outsider = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 3.0));
        try (StompTestClient intruder = client(outsider.accessToken());
             StompTestClient brand = client(confirmed.brand.accessToken())) {
            @SuppressWarnings("unchecked")
            BlockingQueue<Map> errors = intruder.subscribe("/user/queue/errors", Map.class);
            BlockingQueue<ChatEventView> brandInbox = brand.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);

            intruder.send("/app/chat.send", Map.of("conversationId", conversationId, "messageType", "TEXT", "content", "intrusion"));

            Map<?, ?> error = errors.poll(10, TimeUnit.SECONDS);
            assertThat(error).isNotNull();
            assertThat(error.get("code")).isEqualTo("RESOURCE_NOT_FOUND");
            assertThat(brandInbox.poll(2, TimeUnit.SECONDS)).isNull(); // rien n'est diffusé
        }
        JsonNode history = body(getJson("/api/v1/conversations/" + conversationId + "/messages", confirmed.brand.accessToken()));
        assertThat(history.get("totalElements").asInt()).isEqualTo(1); // seul le message système
    }

    @Test
    void invalidMessagesSentOverWebSocketAreReportedToTheSenderOnly() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient audio = client(confirmed.audio.accessToken())) {
            @SuppressWarnings("unchecked")
            BlockingQueue<Map> errors = audio.subscribe("/user/queue/errors", Map.class);
            Thread.sleep(500);

            audio.send("/app/chat.send", Map.of("conversationId", conversationId, "messageType", "SYSTEM", "content", "faux"));

            Map<?, ?> error = errors.poll(10, TimeUnit.SECONDS);
            assertThat(error).isNotNull();
            assertThat(error.get("code")).isEqualTo("VALIDATION_FAILED");
        }
    }

    @Test
    void connectionRequiresAValidAccessToken() throws Exception {
        givenAConfirmedBooking();

        for (String token : new String[]{null, "not-a-jwt", confirmed.brand.accessToken() + "tampered"}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
                try (StompTestClient c = client(token)) {
                    String error = c.nextError(5);
                    if (error != null) {
                        throw new IllegalStateException(error);
                    }
                    assertThat(c.isConnected()).isFalse();
                    throw new IllegalStateException("rejected");
                }
            }).as("token=" + token).isInstanceOf(Exception.class);
        }
    }

    @Test
    void onlyTheConversationTopicsAndOwnQueuesAreSubscribable() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient brand = client(confirmed.brand.accessToken())) {
            brand.subscribe("/topic/anything-else", Object.class);

            String error = brand.nextError(10);

            assertThat(error).isNotNull();
        }
        try (StompTestClient brand = client(confirmed.brand.accessToken())) {
            brand.subscribe("/topic/conversations/" + UUID.randomUUID(), Object.class); // conversation inconnue

            assertThat(brand.nextError(10)).isNotNull();
        }
    }

    @Test
    void sendingToAnyOtherDestinationIsRefused() throws Exception {
        givenAConfirmedBooking();
        try (StompTestClient brand = client(confirmed.brand.accessToken())) {
            brand.send("/app/admin.delete-everything", Map.of("x", 1));

            assertThat(brand.nextError(10)).isNotNull();
        }
    }
}
