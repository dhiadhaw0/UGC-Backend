package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yougc.dto.Actor;
import com.yougc.exception.ApiException;
import com.yougc.util.AesGcmCipher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * Droit d'accès (RGPD) : toutes les données personnelles d'un utilisateur, au format JSON. Y figurent ses scores
 * (performance, fiabilité, Brand Fit par campagne) et ses adresses de livraison déchiffrées — une personne a le droit de
 * savoir ce que la plateforme calcule sur elle. Jamais le hash du mot de passe, les jetons ni les données d'autres
 * utilisateurs (adresses des créateurs d'une marque, messages reçus).
 */
@Service
public class DataExportService {

    public static final String FORMAT = "yougc-export-v1";

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    private final AesGcmCipher cipher;
    private final AuditService audit;
    private final Clock clock;

    public DataExportService(JdbcClient jdbc, ObjectMapper mapper, AesGcmCipher cipher, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.cipher = cipher;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public JsonNode export(Actor actor) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Administrator accounts have no personal profile to export");
        }
        UUID user = actor.userId();
        UUID brand = idOf("SELECT id FROM brands WHERE user_id = :user", user);
        UUID creator = idOf("SELECT id FROM creators WHERE user_id = :user", user);
        Map<String, Object> p = new java.util.HashMap<>();
        p.put("user", user);
        p.put("brand", brand == null ? new UUID(0, 0) : brand);
        p.put("creator", creator == null ? new UUID(0, 0) : creator);

        ObjectNode root = mapper.createObjectNode();
        root.put("format", FORMAT);
        root.put("generatedAt", clock.instant().toString());
        root.set("account", one("SELECT id, email, user_type, first_name, last_name, phone, avatar_url, email_verified, status, locale, "
                + "created_at, last_login_at FROM users WHERE id = :user", p));

        if (brand != null) {
            root.set("brand", one("SELECT company_name, industry, website, description, logo_url, location, target_geo, target_age, "
                    + "target_gender, default_budget, currency, created_at FROM brands WHERE id = :brand", p));
            root.set("campaigns", many("SELECT id, name, objective, product_type, product_description, status, target_reach, budget_total, "
                    + "expected_creators, start_date, end_date, tone, platforms, target_countries, formats, created_at "
                    + "FROM ugc_campaigns WHERE brand_id = :brand ORDER BY created_at", p));
            root.set("bookings", many("SELECT id, status, total_cost, platform_fee, shoot_date, shoot_location, notes, created_at "
                    + "FROM bookings WHERE brand_id = :brand ORDER BY created_at", p));
            root.set("payments", many("SELECT id, booking_id, ugc_campaign_id, amount, platform_fee, currency, status, paid_at "
                    + "FROM payments WHERE brand_id = :brand ORDER BY created_at", p));
        }
        if (creator != null) {
            exportCreator(root, p);
        }

        root.set("reviewsWritten", many("SELECT booking_id, rating, comment, created_at FROM reviews WHERE reviewer_id = :user ORDER BY created_at", p));
        root.set("reviewsReceived", many("SELECT booking_id, rating, comment, created_at FROM reviews WHERE reviewee_id = :user ORDER BY created_at", p));
        root.set("disputesOpened", many("SELECT booking_id, reason, status, resolution, created_at FROM disputes WHERE opened_by = :user ORDER BY created_at", p));
        root.set("messagesSent", many("SELECT conversation_id, content, message_type, file_url, created_at FROM messages "
                + "WHERE sender_id = :user ORDER BY created_at", p));
        root.set("filesUploaded", many("SELECT storage_key, mime_type, size_bytes, purpose, scan_status, created_at FROM files "
                + "WHERE owner_id = :user AND deleted_at IS NULL ORDER BY created_at", p));
        root.set("reportsFiled", many("SELECT target_type, target_id, reason, details, status, created_at FROM content_reports "
                + "WHERE reporter_id = :user ORDER BY created_at", p));
        root.set("notifications", many("SELECT type, title, body, read_at, created_at FROM notifications WHERE user_id = :user ORDER BY created_at", p));
        root.set("notificationPreferences", many("SELECT channel, type, enabled FROM notification_preferences WHERE user_id = :user ORDER BY channel, type", p));
        root.set("devices", many("SELECT platform, last_seen_at, created_at FROM device_tokens WHERE user_id = :user ORDER BY created_at", p));
        root.set("loginHistory", many("SELECT success, reason, ip, user_agent, created_at FROM login_events WHERE user_id = :user "
                + "ORDER BY created_at DESC LIMIT 200", p));
        audit.record(user, "DATA_EXPORTED", "User", user, null, Map.of("format", FORMAT));
        return root;
    }

    private void exportCreator(ObjectNode root, Map<String, Object> p) {
        root.set("creator", one("SELECT display_name, username, bio, primary_role, location, country, budget_tier, rate_min, rate_max, currency, "
                + "is_available, portfolio_url, experience_years, verification_status, rating_avg, rating_count, tier, created_at "
                + "FROM creators WHERE id = :creator", p));
        root.set("portfolio", many("SELECT media_url, media_type, title, description, position, created_at FROM creator_portfolio_items "
                + "WHERE creator_id = :creator AND deleted_at IS NULL ORDER BY position", p));
        root.set("availability", many("SELECT start_date, end_date, kind FROM creator_availability WHERE creator_id = :creator ORDER BY start_date", p));
        root.set("payoutAccount", one("SELECT stripe_account_id, onboarding_status, charges_enabled, payouts_enabled FROM creator_payout_accounts "
                + "WHERE creator_id = :creator", p));
        root.set("ugcProfile", one("SELECT handle, platform, tier, avg_views, engagement_rate, posting_frequency, audience_geo, audience_age, "
                + "audience_gender, performance_score, reliability_score, acceptance_rate, delivery_time_days, price_per_video, accepts_gifted, "
                + "accepts_paid, last_synced_at FROM ugc_creator_profiles WHERE creator_id = :creator", p));
        root.set("scoreHistory", many("SELECT reliability_score, performance_score, late_deliveries, declines, computed_at FROM creator_score_history "
                + "WHERE creator_id = :creator ORDER BY computed_at", p));
        root.set("categories", many("SELECT c.name FROM creator_category_mapping m JOIN creator_categories c ON c.id = m.category_id "
                + "WHERE m.creator_id = :creator ORDER BY c.name", p));
        root.set("tags", many("SELECT t.type, t.value FROM creator_tag_mapping m JOIN creator_tags t ON t.id = m.tag_id "
                + "WHERE m.creator_id = :creator ORDER BY t.type, t.value", p));
        root.set("bookingMemberships", many("SELECT booking_id, role, rate, invite_status, responded_at FROM booking_members "
                + "WHERE creator_id = :creator ORDER BY created_at", p));
        root.set("deliveries", many("SELECT d.booking_id, d.status, d.submitted_at, d.reviewed_at, d.review_comment, d.revision_count, "
                + "(SELECT coalesce(jsonb_agg(jsonb_build_object('fileUrl', f.file_url, 'fileType', f.file_type, 'uploadedAt', f.uploaded_at)), '[]'::jsonb) "
                + "FROM delivery_files f WHERE f.delivery_id = d.id) AS files FROM deliveries d WHERE d.creator_id = :creator ORDER BY d.created_at", p));
        root.set("campaignParticipations", many("SELECT id, campaign_id, status, price, estimated_views, brand_fit_score, delivery_deadline, "
                + "offered_at, responded_at FROM campaign_creators WHERE creator_id = :creator ORDER BY created_at", p));
        root.set("campaignContents", many("SELECT d.campaign_creator_id, d.type, d.file_url, d.status, d.revision_count, d.review_comment, d.uploaded_at "
                + "FROM ugc_deliverables d JOIN campaign_creators cc ON cc.id = d.campaign_creator_id WHERE cc.creator_id = :creator "
                + "ORDER BY d.uploaded_at", p));
        root.set("insights", many("SELECT i.campaign_creator_id, i.post_url, i.views, i.likes, i.comments, i.shares, i.saves, i.engagement_rate, "
                + "i.source, i.fetched_at FROM ugc_insights i JOIN campaign_creators cc ON cc.id = i.campaign_creator_id "
                + "WHERE cc.creator_id = :creator ORDER BY i.fetched_at", p));
        root.set("paymentShares", many("SELECT payment_id, amount, platform_fee, status, released_at FROM payment_splits "
                + "WHERE creator_id = :creator ORDER BY created_at", p));
        root.set("aiScores", many("SELECT campaign_id, model_version, source, score, created_at FROM ai_prediction_logs "
                + "WHERE creator_id = :creator AND kind = 'SCORE' ORDER BY created_at", p));
        ArrayNode shipping = many("SELECT s.campaign_creator_id, s.address, s.carrier, s.tracking_number, s.status, s.shipped_at, s.received_at "
                + "FROM ugc_shipping s JOIN campaign_creators cc ON cc.id = s.campaign_creator_id WHERE cc.creator_id = :creator ORDER BY s.created_at", p);
        for (JsonNode row : shipping) { // l'adresse est stockée chiffrée : l'export la restitue en clair à son propriétaire
            if (row instanceof ObjectNode o && o.hasNonNull("address")) {
                o.put("address", cipher.decrypt(o.get("address").asText()));
            }
        }
        root.set("shipping", shipping);
    }

    // ------------------------------------------------------------------ requêtes

    private UUID idOf(String sql, UUID user) {
        return jdbc.sql(sql).param("user", user).query(UUID.class).optional().orElse(null);
    }

    private ArrayNode many(String sql, Map<String, Object> params) {
        String json = jdbc.sql("SELECT coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text FROM (" + sql + ") t")
                .params(params).query(String.class).single();
        try {
            return (ArrayNode) mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not build the data export", e);
        }
    }

    private JsonNode one(String sql, Map<String, Object> params) {
        ArrayNode rows = many(sql, params);
        return rows.isEmpty() ? mapper.nullNode() : rows.get(0);
    }
}
