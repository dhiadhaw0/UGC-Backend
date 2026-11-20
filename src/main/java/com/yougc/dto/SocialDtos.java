package com.yougc.dto;

import com.yougc.enums.ConnectionStatus;
import com.yougc.enums.SocialPlatform;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** DTO des connexions aux réseaux sociaux (lecture automatique des statistiques). */
public final class SocialDtos {

    private SocialDtos() {
    }

    /**
     * PUT /creators/me/social-connections/{platform} : le jeton obtenu par l'application avec le SDK du réseau. Il est chiffré
     * dès la réception et n'est jamais renvoyé.
     */
    public record ConnectSocialRequest(@NotBlank @Size(max = 4000) String accessToken, @Size(max = 4000) String refreshToken,
                                       @Min(1) Long expiresInSeconds) {
    }

    /** Jamais de jeton : seulement l'état de la connexion. */
    public record SocialConnectionView(SocialPlatform platform, ConnectionStatus status, Instant expiresAt, Instant lastSyncedAt) {
    }
}
