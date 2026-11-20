package com.yougc.service;

import com.yougc.dto.SocialDtos.ConnectSocialRequest;
import com.yougc.dto.SocialDtos.SocialConnectionView;
import com.yougc.entity.SocialConnection;
import com.yougc.enums.ConnectionStatus;
import com.yougc.enums.SocialPlatform;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.SocialConnectionRepository;
import com.yougc.util.AesGcmCipher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Connexions d'un créateur à ses réseaux (autorisation de lecture des statistiques). Les jetons sont chiffrés au repos
 * (AES-256-GCM) et ne quittent jamais le backend : l'API ne renvoie que l'état de la connexion.
 */
@Service
public class SocialConnectionService {

    private final SocialConnectionRepository connections;
    private final CreatorProfileService profiles;
    private final AesGcmCipher cipher;
    private final Clock clock;

    public SocialConnectionService(SocialConnectionRepository connections, CreatorProfileService profiles, AesGcmCipher cipher, Clock clock) {
        this.connections = connections;
        this.profiles = profiles;
        this.cipher = cipher;
        this.clock = clock;
    }

    @Transactional
    public SocialConnectionView connect(UUID userId, SocialPlatform platform, ConnectSocialRequest request) {
        UUID creatorId = profiles.creatorIdOf(userId);
        String access = cipher.encrypt(request.accessToken());
        String refresh = request.refreshToken() == null || request.refreshToken().isBlank() ? null : cipher.encrypt(request.refreshToken());
        Instant expiresAt = request.expiresInSeconds() == null ? null : clock.instant().plusSeconds(request.expiresInSeconds());
        SocialConnection connection = connections.findByCreatorIdAndPlatform(creatorId, platform).orElse(null);
        if (connection == null) {
            connection = connections.save(new SocialConnection(creatorId, platform, access, refresh, expiresAt));
        } else {
            connection.replaceTokens(access, refresh, expiresAt);
        }
        return view(connection);
    }

    @Transactional(readOnly = true)
    public List<SocialConnectionView> mine(UUID userId) {
        return connections.findByCreatorIdOrderByPlatformAsc(profiles.creatorIdOf(userId)).stream().map(SocialConnectionService::view).toList();
    }

    @Transactional
    public void disconnect(UUID userId, SocialPlatform platform) {
        SocialConnection connection = connections.findByCreatorIdAndPlatform(profiles.creatorIdOf(userId), platform)
                .orElseThrow(() -> new ResourceNotFoundException("social connection", platform));
        connection.revoke(clock.instant());
    }

    // ------------------------------------------------------------------ usage interne (synchronisation)

    /** Jeton en clair d'une connexion active, pour un appel à l'API du réseau (jamais exposé ni journalisé). */
    @Transactional(readOnly = true)
    public Optional<ActiveToken> activeToken(UUID creatorId, SocialPlatform platform) {
        return connections.findByCreatorIdAndPlatform(creatorId, platform)
                .filter(c -> c.getStatus() == ConnectionStatus.ACTIVE)
                .map(c -> new ActiveToken(c.getId(), cipher.decrypt(c.getAccessTokenEnc())));
    }

    /** @return true si la connexion était active (le créateur doit alors être prévenu, une seule fois) */
    @Transactional
    public boolean markExpired(UUID connectionId) {
        return connections.findById(connectionId).filter(c -> c.getStatus() == ConnectionStatus.ACTIVE).map(c -> {
            c.markExpired();
            return true;
        }).orElse(false);
    }

    @Transactional
    public void markSynced(UUID connectionId) {
        connections.findById(connectionId).ifPresent(c -> c.markSynced(clock.instant()));
    }

    public record ActiveToken(UUID connectionId, String token) {
    }

    private static SocialConnectionView view(SocialConnection c) {
        return new SocialConnectionView(c.getPlatform(), c.getStatus(), c.getExpiresAt(), c.getLastSyncedAt());
    }
}
