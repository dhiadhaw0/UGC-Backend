package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.dto.ChatDtos.ChatEventView;
import com.yougc.service.ChatRelay;
import com.yougc.support.AbstractBookingTest;
import com.yougc.support.StompTestClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Relais Redis du chat : un message publié par une autre instance atteint les abonnés STOMP de celle-ci. */
class ChatRelayIT extends AbstractBookingTest {

    @Autowired
    private StringRedisTemplate redis;

    private String conversationOf(Scenario s) throws Exception {
        acceptAllAndConfirm(s);
        for (JsonNode c : body(getJson("/api/v1/conversations", s.brand.accessToken()))) {
            return c.get("id").asText();
        }
        throw new IllegalStateException("no conversation");
    }

    @Test
    void aMessagePublishedByAnotherInstanceReachesLocalSubscribers() throws Exception {
        Scenario s = scenario();
        String conversationId = conversationOf(s);
        try (StompTestClient brand = new StompTestClient(json).connect(port, s.brand.accessToken())) {
            BlockingQueue<ChatEventView> inbox = brand.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);

            // ce que publierait l'instance B : la même enveloppe que ChatRelay#broadcast
            UUID other = UUID.randomUUID();
            redis.convertAndSend(ChatRelay.CHANNEL, "{\"destination\":\"/topic/conversations/" + conversationId
                    + "\",\"event\":{\"type\":\"READ\",\"conversationId\":\"" + conversationId + "\",\"userId\":\"" + other
                    + "\",\"at\":\"2026-11-20T10:00:00Z\"}}");

            ChatEventView event = inbox.poll(10, TimeUnit.SECONDS);
            assertThat(event).isNotNull();
            assertThat(event.type()).isEqualTo(ChatEventView.Type.READ);
            assertThat(event.userId()).isEqualTo(other);
        }
    }

    @Test
    void aForgedDestinationInTheChannelNeverReachesAnyone() throws Exception {
        Scenario s = scenario();
        String conversationId = conversationOf(s);
        try (StompTestClient brand = new StompTestClient(json).connect(port, s.brand.accessToken())) {
            BlockingQueue<ChatEventView> inbox = brand.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);
            redis.convertAndSend(ChatRelay.CHANNEL, "{\"destination\":\"/topic/secret\",\"event\":{\"type\":\"READ\"}}");
            redis.convertAndSend(ChatRelay.CHANNEL, "garbage");
            assertThat(inbox.poll(1500, TimeUnit.MILLISECONDS)).isNull();
        }
    }

    @Test
    void aMessageSentOnThisInstanceIsDeliveredExactlyOnce() throws Exception {
        Scenario s = scenario();
        String conversationId = conversationOf(s);
        try (StompTestClient brand = new StompTestClient(json).connect(port, s.brand.accessToken())) {
            BlockingQueue<ChatEventView> inbox = brand.subscribe("/topic/conversations/" + conversationId, ChatEventView.class);
            Thread.sleep(500);
            postJson("/api/v1/conversations/" + conversationId + "/messages", s.videographer.accessToken(),
                    java.util.Map.of("messageType", "TEXT", "content", "Une seule fois")).andExpect(
                    org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
            ChatEventView first = inbox.poll(10, TimeUnit.SECONDS);
            assertThat(first).isNotNull();
            assertThat(first.message().content()).isEqualTo("Une seule fois");
            assertThat(inbox.poll(1500, TimeUnit.MILLISECONDS)).isNull(); // pas de doublon (relais + diffusion locale)
        }
    }
}
