package com.yougc.entity;

import com.yougc.enums.MessageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

@Entity
@Table(name = "messages")
@SQLRestriction("deleted_at is null")
public class Message extends BaseEntity {

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private UUID conversationId;

    /** null pour les messages SYSTEM. */
    @Column(name = "sender_id", updatable = false)
    private UUID senderId;

    @Column(name = "content", updatable = false)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, updatable = false)
    private MessageType messageType;

    @Column(name = "file_url", updatable = false)
    private String fileUrl;

    protected Message() {
        // JPA
    }

    public Message(UUID conversationId, UUID senderId, String content, MessageType messageType, String fileUrl) {
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.content = content;
        this.messageType = messageType;
        this.fileUrl = fileUrl;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public UUID getSenderId() {
        return senderId;
    }

    public String getContent() {
        return content;
    }

    public MessageType getMessageType() {
        return messageType;
    }

    public String getFileUrl() {
        return fileUrl;
    }
}
