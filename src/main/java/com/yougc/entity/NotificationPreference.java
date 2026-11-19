package com.yougc.entity;

import com.yougc.enums.NotificationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Préférence d'un utilisateur pour un (canal, type). Absente = activée (sauf défauts par type). */
@Entity
@Table(name = "notification_preferences")
@SQLRestriction("deleted_at is null")
public class NotificationPreference extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false)
    private NotificationChannel channel;

    @Column(name = "type", nullable = false, updatable = false)
    private String type;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    protected NotificationPreference() {
        // JPA
    }

    public NotificationPreference(UUID userId, NotificationChannel channel, String type, boolean enabled) {
        this.userId = userId;
        this.channel = channel;
        this.type = type;
        this.enabled = enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public UUID getUserId() {
        return userId;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public String getType() {
        return type;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
