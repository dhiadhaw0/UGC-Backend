package com.yougc.entity;

import com.yougc.enums.ConnectionStatus;
import com.yougc.enums.SocialPlatform;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/**
 * Autorisation donnée par un créateur de lire les statistiques de ses publications sur un réseau. Les jetons sont stockés
 * chiffrés (AES-256-GCM) : cette entité ne voit jamais un jeton en clair.
 */
@Entity
@Table(name = "creator_social_connections")
@SQLRestriction("deleted_at is null")
public class SocialConnection extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, updatable = false)
    private SocialPlatform platform;

    @Column(name = "access_token_enc", nullable = false)
    private String accessTokenEnc;

    @Column(name = "refresh_token_enc")
    private String refreshTokenEnc;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ConnectionStatus status = ConnectionStatus.ACTIVE;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    protected SocialConnection() {
        // JPA
    }

    public SocialConnection(UUID creatorId, SocialPlatform platform, String accessTokenEnc, String refreshTokenEnc, Instant expiresAt) {
        this.creatorId = creatorId;
        this.platform = platform;
        this.accessTokenEnc = accessTokenEnc;
        this.refreshTokenEnc = refreshTokenEnc;
        this.expiresAt = expiresAt;
    }

    /** Nouveau jeton fourni par le créateur : la connexion redevient active. */
    public void replaceTokens(String accessTokenEnc, String refreshTokenEnc, Instant expiresAt) {
        this.accessTokenEnc = accessTokenEnc;
        this.refreshTokenEnc = refreshTokenEnc;
        this.expiresAt = expiresAt;
        this.status = ConnectionStatus.ACTIVE;
    }

    public void markExpired() {
        this.status = ConnectionStatus.EXPIRED;
    }

    /** Révocation : les jetons sont effacés (pas seulement masqués) et la connexion disparaît. */
    public void revoke(Instant at) {
        this.accessTokenEnc = "";
        this.refreshTokenEnc = null;
        this.expiresAt = null;
        markDeleted(at);
    }

    public void markSynced(Instant at) {
        this.lastSyncedAt = at;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public SocialPlatform getPlatform() {
        return platform;
    }

    public String getAccessTokenEnc() {
        return accessTokenEnc;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public ConnectionStatus getStatus() {
        return status;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }
}
