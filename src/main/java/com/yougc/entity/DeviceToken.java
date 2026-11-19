package com.yougc.entity;

import com.yougc.enums.DevicePlatform;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Jeton d'appareil pour les notifications push. Un même jeton ne peut appartenir qu'à un utilisateur. */
@Entity
@Table(name = "device_tokens")
@SQLRestriction("deleted_at is null")
public class DeviceToken extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token", nullable = false, updatable = false)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false)
    private DevicePlatform platform;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    protected DeviceToken() {
        // JPA
    }

    public DeviceToken(UUID userId, String token, DevicePlatform platform, Instant lastSeenAt) {
        this.userId = userId;
        this.token = token;
        this.platform = platform;
        this.lastSeenAt = lastSeenAt;
    }

    /** L'appareil a changé de compte ou se reconnecte. */
    public void reassign(UUID userId, DevicePlatform platform, Instant seenAt) {
        this.userId = userId;
        this.platform = platform;
        this.lastSeenAt = seenAt;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getToken() {
        return token;
    }

    public DevicePlatform getPlatform() {
        return platform;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }
}
