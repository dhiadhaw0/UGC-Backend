package com.yougc.controller;

import com.yougc.dto.ChatDtos.WsSendPayload;
import com.yougc.exception.ApiException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.service.ChatService;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

/**
 * STOMP : les clients envoient sur {@code /app/chat.send} et s'abonnent à {@code /topic/conversations/{id}}.
 * L'authentification et le contrôle des abonnements sont faits par {@code StompAuthChannelInterceptor}.
 */
@Controller
public class ChatWebSocketController {

    private final ChatService chat;

    public ChatWebSocketController(ChatService chat) {
        this.chat = chat;
    }

    @MessageMapping("/chat.send")
    public void send(@Payload WsSendPayload payload, Principal principal) {
        chat.send(UUID.fromString(principal.getName()), payload.conversationId(), payload.messageType(),
                payload.content(), payload.storageKey());
    }

    /** Les erreurs sont renvoyées à l'expéditeur seul, sur /user/queue/errors. */
    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> handleError(Exception ex) {
        if (ex instanceof ApiException api) {
            return Map.of("code", api.getCode(), "message", api.getMessage());
        }
        if (ex instanceof ResourceNotFoundException) {
            return Map.of("code", "RESOURCE_NOT_FOUND", "message", "Conversation not found");
        }
        return Map.of("code", "INTERNAL_ERROR", "message", "The message could not be processed");
    }
}
