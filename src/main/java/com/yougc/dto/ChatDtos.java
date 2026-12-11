package com.yougc.dto;

import com.yougc.enums.FileScanStatus;
import com.yougc.enums.MessageType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO de la messagerie (REST et WebSocket STOMP). */
public final class ChatDtos {

    private ChatDtos() {
    }

    /**
     * Corps de POST /conversations/{id}/messages. Le type SYSTEM est réservé au serveur. Une pièce jointe (FILE) se téléverse
     * d'abord par URL pré-signée ({@code POST /conversations/{id}/uploads/presign}) puis se référence par sa {@code storageKey} :
     * aucune URL externe n'est acceptée.
     */
    public record SendMessageRequest(
            @NotNull MessageType messageType,
            @Size(max = 4000) String content,
            @Size(max = 500) String storageKey) {
    }

    /** Message STOMP envoyé sur /app/chat.send. */
    public record WsSendPayload(
            @NotNull UUID conversationId,
            @NotNull MessageType messageType,
            @Size(max = 4000) String content,
            @Size(max = 500) String storageKey) {
    }

    /**
     * {@code fileUrl} : URL de téléchargement pré-signée, présente seulement si {@code scanStatus} = CLEAN. Un message retiré par
     * la modération ({@code hidden}) n'a plus ni contenu ni fichier.
     */
    public record MessageView(UUID id, UUID conversationId, UUID senderId, String senderName, MessageType messageType,
                              String content, String fileUrl, Instant createdAt, FileScanStatus scanStatus, boolean hidden) {
    }

    /** {@code bookingId} ou {@code ugcCampaignId} : exactement un des deux est renseigné. */
    public record ConversationView(UUID id, UUID bookingId, UUID ugcCampaignId, MessageView lastMessage, long unreadCount,
                                   Instant createdAt, UUID quoteId) {
    }

    /** Événement diffusé sur /topic/conversations/{id} : un nouveau message, un accusé de lecture ou une mise à jour. */
    public record ChatEventView(Type type, UUID conversationId, MessageView message, UUID userId, Instant at) {
        /** UPDATED : un message déjà diffusé a changé (fichier analysé, message retiré par la modération). */
        public enum Type {
            MESSAGE, READ, UPDATED
        }
    }
}
