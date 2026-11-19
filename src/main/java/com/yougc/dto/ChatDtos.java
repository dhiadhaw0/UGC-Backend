package com.yougc.dto;

import com.yougc.enums.MessageType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO de la messagerie (REST et WebSocket STOMP). */
public final class ChatDtos {

    private ChatDtos() {
    }

    /** Corps de POST /conversations/{id}/messages. Le type SYSTEM est réservé au serveur. */
    public record SendMessageRequest(
            @NotNull MessageType messageType,
            @Size(max = 4000) String content,
            @Size(max = 600) @Pattern(regexp = "^(https?://\\S+)?$", message = "must be an http(s) URL") String fileUrl) {
    }

    /** Message STOMP envoyé sur /app/chat.send. */
    public record WsSendPayload(
            @NotNull UUID conversationId,
            @NotNull MessageType messageType,
            @Size(max = 4000) String content,
            @Size(max = 600) @Pattern(regexp = "^(https?://\\S+)?$", message = "must be an http(s) URL") String fileUrl) {
    }

    public record MessageView(UUID id, UUID conversationId, UUID senderId, String senderName, MessageType messageType,
                              String content, String fileUrl, Instant createdAt) {
    }

    public record ConversationView(UUID id, UUID bookingId, MessageView lastMessage, long unreadCount, Instant createdAt) {
    }

    /** Événement diffusé sur /topic/conversations/{id} : un nouveau message ou un accusé de lecture. */
    public record ChatEventView(Type type, UUID conversationId, MessageView message, UUID userId, Instant at) {
        public enum Type {
            MESSAGE, READ
        }
    }
}
