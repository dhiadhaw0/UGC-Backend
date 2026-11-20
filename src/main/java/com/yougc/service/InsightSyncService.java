package com.yougc.service;

import com.yougc.config.InsightProperties;
import com.yougc.enums.NotificationType;
import com.yougc.enums.SocialPlatform;
import com.yougc.service.InsightCollector.Metrics;
import com.yougc.service.InsightCollector.SocialAuthExpiredException;
import com.yougc.service.InsightCollector.SocialUnavailableException;
import com.yougc.util.PostUrls;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Relevé automatique des statistiques des publications (spec : {@code InsightSyncJob}). Le créateur (ou la marque) donne une
 * première fois l'adresse de la publication ; ensuite, tant que son suivi n'est pas terminé, le backend relit les chiffres
 * auprès du réseau (au plus une fois par {@code insight_sync_hours}, pendant {@code insight_sync_days}) et enregistre un
 * nouvel instantané de source API. Une panne d'un réseau n'empêche jamais les autres ; un jeton refusé marque la connexion
 * expirée et prévient le créateur une seule fois.
 */
@Service
public class InsightSyncService {

    private static final Logger log = LoggerFactory.getLogger(InsightSyncService.class);

    /** Dernier relevé d'une publication suivie. */
    private record Tracked(UUID campaignCreatorId, UUID campaignId, UUID creatorId, String postUrl, Instant lastFetchedAt, Instant firstFetchedAt) {
    }

    private final JdbcClient jdbc;
    private final InsightProperties props;
    private final Map<SocialPlatform, InsightCollector> collectors = new EnumMap<>(SocialPlatform.class);
    private final SocialConnectionService connections;
    private final AnalyticsService analytics;
    private final NotificationService notifications;
    private final CreatorProfileService creatorProfiles;
    private final PlatformSettingsService settings;
    private final MeterRegistry metrics;
    private final TransactionTemplate tx;
    private final Clock clock;

    public InsightSyncService(JdbcClient jdbc, InsightProperties props, List<InsightCollector> collectorList,
                              SocialConnectionService connections, AnalyticsService analytics, NotificationService notifications,
                              CreatorProfileService creatorProfiles, PlatformSettingsService settings, MeterRegistry metrics,
                              TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        collectorList.forEach(c -> collectors.put(c.platform(), c));
        this.connections = connections;
        this.analytics = analytics;
        this.notifications = notifications;
        this.creatorProfiles = creatorProfiles;
        this.settings = settings;
        this.metrics = metrics;
        this.tx = tx;
        this.clock = clock;
    }

    /** @return nombre d'instantanés enregistrés */
    public int syncAll() {
        if (!props.enabled()) {
            return 0;
        }
        Instant now = clock.instant();
        Duration interval = settings.getHours("insight_sync_hours");
        Duration window = settings.getDays("insight_sync_days");
        int recorded = 0;
        for (Tracked t : tracked()) {
            if (t.lastFetchedAt().plus(interval).isAfter(now) || t.firstFetchedAt().plus(window).isBefore(now)) {
                continue; // relevé trop récent, ou suivi terminé
            }
            try {
                recorded += sync(t) ? 1 : 0;
            } catch (RuntimeException e) {
                metrics.counter("yougc.insights.sync", "platform", "unknown", "outcome", "error").increment();
                log.error("Insight sync failed for campaign creator {}: {}", t.campaignCreatorId(), e.getMessage());
            }
        }
        return recorded;
    }

    private boolean sync(Tracked t) {
        Optional<SocialPlatform> platform = PostUrls.platformOf(t.postUrl());
        if (platform.isEmpty()) {
            count("unknown", "unsupported");
            return false;
        }
        InsightCollector collector = collectors.get(platform.get());
        if (collector == null || !collector.available()) {
            count(platform.get().name(), "not_configured");
            return false;
        }
        String token = null;
        UUID connectionId = null;
        if (collector.needsCreatorToken()) {
            var active = connections.activeToken(t.creatorId(), platform.get());
            if (active.isEmpty()) {
                count(platform.get().name(), "no_connection");
                return false;
            }
            token = active.get().token();
            connectionId = active.get().connectionId();
        }
        Optional<Metrics> fetched;
        try {
            fetched = collector.fetch(t.postUrl(), token); // appel réseau : hors transaction
        } catch (SocialAuthExpiredException e) {
            expire(platform.get(), t, connectionId);
            return false;
        } catch (SocialUnavailableException e) {
            count(platform.get().name(), "unavailable");
            log.warn("{} unavailable for campaign creator {}: {}", platform.get(), t.campaignCreatorId(), e.getMessage());
            return false;
        }
        if (fetched.isEmpty()) {
            count(platform.get().name(), "not_found");
            return false;
        }
        Boolean saved = tx.execute(s -> analytics.recordFromApi(t.campaignId(), t.campaignCreatorId(), t.creatorId(), t.postUrl(), fetched.get()));
        if (!Boolean.TRUE.equals(saved)) {
            count(platform.get().name(), "inconsistent");
            return false;
        }
        if (connectionId != null) {
            connections.markSynced(connectionId);
        }
        count(platform.get().name(), "recorded");
        return true;
    }

    private void expire(SocialPlatform platform, Tracked t, UUID connectionId) {
        count(platform.name(), "token_expired");
        if (connectionId != null && connections.markExpired(connectionId)) {
            notifications.notify(creatorProfiles.userIdOfCreator(t.creatorId()), NotificationType.SOCIAL_CONNECTION_EXPIRED, platform.name(),
                    Map.of("platform", platform.name()));
        }
    }

    private void count(String platform, String outcome) {
        metrics.counter("yougc.insights.sync", "platform", platform, "outcome", outcome).increment();
    }

    /** Dernier relevé de chaque contenu publié (créateur livré ou payé), avec la date de son tout premier relevé. */
    private List<Tracked> tracked() {
        return jdbc.sql("""
                SELECT DISTINCT ON (i.campaign_creator_id)
                       i.campaign_creator_id, cc.campaign_id, cc.creator_id, i.post_url, i.fetched_at AS last_at,
                       (SELECT min(f.fetched_at) FROM ugc_insights f
                         WHERE f.campaign_creator_id = i.campaign_creator_id AND f.deleted_at IS NULL) AS first_at
                  FROM ugc_insights i
                  JOIN campaign_creators cc ON cc.id = i.campaign_creator_id
                 WHERE i.deleted_at IS NULL AND cc.deleted_at IS NULL AND cc.status IN ('DELIVERED', 'PAID')
                 ORDER BY i.campaign_creator_id, i.fetched_at DESC, i.id DESC
                """).query((rs, n) -> new Tracked(rs.getObject("campaign_creator_id", UUID.class), rs.getObject("campaign_id", UUID.class),
                rs.getObject("creator_id", UUID.class), rs.getString("post_url"), instant(rs.getTimestamp("last_at")),
                instant(rs.getTimestamp("first_at")))).list();
    }

    private static Instant instant(Timestamp t) {
        return t.toInstant();
    }
}
