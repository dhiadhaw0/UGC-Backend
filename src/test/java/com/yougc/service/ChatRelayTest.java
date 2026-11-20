package com.yougc.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.dto.ChatDtos.ChatEventView;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ChatRelayTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final SimpMessagingTemplate broker = Mockito.mock(SimpMessagingTemplate.class);
    private final StringRedisTemplate redis = Mockito.mock(StringRedisTemplate.class);

    private ChatRelay relay(boolean enabled) {
        return new ChatRelay(broker, redis, mapper, enabled);
    }

    private static DefaultMessage message(String json) {
        return new DefaultMessage(ChatRelay.CHANNEL.getBytes(StandardCharsets.UTF_8), json.getBytes(StandardCharsets.UTF_8));
    }

    private ChatEventView event() {
        return new ChatEventView(ChatEventView.Type.READ, UUID.randomUUID(), null, UUID.randomUUID(), Instant.parse("2026-11-20T10:00:00Z"));
    }

    @Test
    void aBroadcastGoesThroughRedisSoEveryInstanceDeliversIt() {
        relay(true).broadcast("/topic/conversations/abc", event());
        verify(redis).convertAndSend(eq(ChatRelay.CHANNEL), org.mockito.ArgumentMatchers.argThat((String s) ->
                s.contains("\"destination\":\"/topic/conversations/abc\"") && s.contains("\"type\":\"READ\"")));
        verify(broker, never()).convertAndSend(anyString(), any(Object.class)); // la livraison locale vient du canal, pas d'ici
    }

    @Test
    void whenRedisFailsTheLocalSubscribersAreStillServed() {
        Mockito.when(redis.convertAndSend(anyString(), anyString())).thenThrow(new IllegalStateException("down"));
        ChatEventView event = event();
        relay(true).broadcast("/topic/conversations/abc", event);
        verify(broker).convertAndSend("/topic/conversations/abc", event);
    }

    @Test
    void withTheRelayDisabledTheBrokerIsUsedDirectly() {
        ChatEventView event = event();
        relay(false).broadcast("/topic/conversations/abc", event);
        verify(broker).convertAndSend("/topic/conversations/abc", event);
        verify(redis, never()).convertAndSend(anyString(), anyString());
    }

    @Test
    void aMessageFromAnotherInstanceIsForwardedToLocalSubscribers() {
        relay(true).onMessage(message("{\"destination\":\"/topic/conversations/abc\",\"event\":{\"type\":\"READ\"}}"), null);
        verify(broker).convertAndSend(eq("/topic/conversations/abc"), any(Object.class));
    }

    @Test
    void forgedOrBrokenMessagesAreIgnored() {
        ChatRelay relay = relay(true);
        relay.onMessage(message("{\"destination\":\"/user/queue/errors\",\"event\":{\"x\":1}}"), null); // autre file : refusé
        relay.onMessage(message("{\"destination\":\"/topic/other\",\"event\":{\"x\":1}}"), null);
        relay.onMessage(message("{\"destination\":\"/topic/conversations/abc\"}"), null); // sans événement
        relay.onMessage(message("{\"destination\":\"/topic/conversations/abc\",\"event\":null}"), null);
        relay.onMessage(message("not json"), null);
        relay.onMessage(message(""), null);
        verify(broker, never()).convertAndSend(anyString(), any(Object.class));
    }
}
