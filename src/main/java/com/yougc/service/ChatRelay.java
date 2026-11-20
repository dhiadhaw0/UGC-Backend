package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * Relais Redis pub/sub du chat : avec plusieurs instances du backend, chaque broker STOMP est en mémoire ; un message
 * posté sur l'instance A doit atteindre les abonnés connectés à l'instance B. Toute diffusion passe donc par Redis, et
 * chaque instance (y compris l'émettrice) la transmet à ses propres abonnés. Redis indisponible : diffusion locale seule
 * (les abonnés des autres instances rattrapent par l'historique en base). Le relais n'accepte que des destinations de
 * conversation : un message forgé dans le canal ne peut pas viser une autre file.
 */
@Service
public class ChatRelay implements MessageListener {

    public static final String CHANNEL = "yougc:chat";
    static final String ALLOWED_PREFIX = ChatService.TOPIC_PREFIX;

    private static final Logger log = LoggerFactory.getLogger(ChatRelay.class);

    private final SimpMessagingTemplate broker;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final boolean enabled;

    public ChatRelay(SimpMessagingTemplate broker, StringRedisTemplate redis, ObjectMapper mapper,
                     @Value("${yougc.chat.redis-relay:true}") boolean enabled) {
        this.broker = broker;
        this.redis = redis;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    /** Diffuse un événement de chat à tous les abonnés de toutes les instances. */
    public void broadcast(String destination, Object event) {
        if (!enabled) {
            broker.convertAndSend(destination, event);
            return;
        }
        try {
            ObjectNode envelope = mapper.createObjectNode();
            envelope.put("destination", destination);
            envelope.set("event", mapper.valueToTree(event));
            redis.convertAndSend(CHANNEL, mapper.writeValueAsString(envelope));
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("Chat relay unavailable, broadcasting on this instance only: {}", e.getMessage());
            broker.convertAndSend(destination, event);
        }
    }

    /** Message reçu du canal Redis : transmis aux abonnés STOMP de cette instance. */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            JsonNode envelope = mapper.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
            String destination = envelope.path("destination").asText("");
            JsonNode event = envelope.get("event");
            if (!destination.startsWith(ALLOWED_PREFIX) || event == null || event.isNull()) {
                log.warn("Ignored a chat relay message with an unexpected destination");
                return;
            }
            broker.convertAndSend(destination, event);
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("Ignored an unreadable chat relay message: {}", e.getMessage());
        }
    }
}
