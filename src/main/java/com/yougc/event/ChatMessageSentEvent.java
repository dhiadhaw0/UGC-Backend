package com.yougc.event;

import java.util.UUID;

/** Un message a été posté (consommé par les notifications push pour les destinataires hors ligne, phase 6). */
public record ChatMessageSentEvent(UUID conversationId, UUID messageId, UUID senderId) {
}
