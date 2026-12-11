package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.exception.ApiException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.security.TokenRevocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Droit à l'effacement (RGPD) : le compte est anonymisé, pas supprimé, parce que les écritures comptables, les
 * bookings et les paiements doivent rester cohérents (obligation de conservation). Concrètement :
 * <ul>
 *   <li>identité, contact, biographie, portfolio, adresses de livraison, jetons, appareils, notifications, historique de
 *       connexion et scores sont effacés ou vidés ; l'e-mail devient inutilisable et peut être réinscrit ;</li>
 *   <li>les messages envoyés sont vidés de leur contenu, les avis perdent leur commentaire (la note reste anonyme) ;</li>
 *   <li>le grand livre, les paiements, les bookings et le journal d'audit sont conservés (l'identifiant ne désigne plus
 *       personne) ;</li>
 *   <li>refus tant qu'un engagement est en cours (booking actif, offre ou campagne en cours, fonds en séquestre) : il
 *       faut d'abord terminer ou annuler, pour ne léser personne.</li>
 * </ul>
 */
@Service
public class AccountErasureService {

    private static final Logger log = LoggerFactory.getLogger(AccountErasureService.class);
    private static final String ACTIVE_BOOKINGS = "('PENDING', 'CONFIRMED', 'IN_PROGRESS', 'DELIVERED', 'DISPUTED')";
    private static final String OPEN_CAMPAIGNS = "('MATCHING', 'ACTIVE', 'REVIEWING')";

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final UgcCampaignService campaigns;
    private final StorageService storage;
    private final TokenRevocation revocation;
    private final AuditService audit;
    private final Clock clock;

    public AccountErasureService(JdbcClient jdbc, PasswordEncoder encoder, UgcCampaignService campaigns, StorageService storage,
                                 TokenRevocation revocation, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.campaigns = campaigns;
        this.storage = storage;
        this.revocation = revocation;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public void erase(Actor actor, String password) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Administrator accounts are managed by another administrator");
        }
        UUID user = actor.userId();
        String hash = jdbc.sql("SELECT password_hash FROM users WHERE id = :id AND deleted_at IS NULL").param("id", user)
                .query(String.class).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Account not found"));
        if (!encoder.matches(password, hash)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_PASSWORD", "The password is incorrect");
        }
        UUID brand = jdbc.sql("SELECT id FROM brands WHERE user_id = :u AND deleted_at IS NULL").param("u", user).query(UUID.class).optional().orElse(null);
        UUID creator = jdbc.sql("SELECT id FROM creators WHERE user_id = :u AND deleted_at IS NULL").param("u", user).query(UUID.class).optional().orElse(null);

        requireNoOpenObligations(brand, creator);

        if (brand != null) {
            // Les campagnes pas encore lancées n'engagent personne : elles sont annulées proprement (historique, offres retirées).
            for (UUID id : jdbc.sql("SELECT id FROM ugc_campaigns WHERE brand_id = :b AND status = 'SETUP' AND deleted_at IS NULL")
                    .param("b", brand).query(UUID.class).list()) {
                campaigns.cancel(actor, id, "Account erased");
            }
        }
        List<String> storageKeys = new ArrayList<>();
        Timestamp now = Timestamp.from(clock.instant());
        if (creator != null) {
            storageKeys.addAll(eraseCreator(creator, now));
        }
        if (brand != null) {
            jdbc.sql("UPDATE brands SET company_name = 'Compte supprimé', industry = NULL, website = NULL, description = NULL, logo_url = NULL, "
                    + "location = NULL, target_geo = NULL, target_age = NULL, target_gender = NULL, default_budget = NULL, "
                    + "deleted_at = :now, updated_at = :now WHERE id = :id").param("now", now).param("id", brand).update();
        }
        storageKeys.addAll(eraseUser(user, now));
        audit.record(user, "ACCOUNT_ERASED", "User", user, null, Map.of("brand", brand != null, "creator", creator != null));
        afterCommit(() -> {
            revocation.revoke(user); // les jetons d'accès déjà émis cessent de fonctionner tout de suite
            deleteObjects(storageKeys);
        });
        log.info("Account {} erased (anonymised)", user);
    }

    // ------------------------------------------------------------------ engagements en cours

    private void requireNoOpenObligations(UUID brand, UUID creator) {
        List<Violation> blockers = new ArrayList<>();
        if (brand != null) {
            count(blockers, "bookings", "SELECT count(*) FROM bookings WHERE brand_id = :id AND status IN " + ACTIVE_BOOKINGS + " AND deleted_at IS NULL",
                    brand, "Finish or cancel your bookings in progress");
            count(blockers, "campaigns", "SELECT count(*) FROM ugc_campaigns WHERE brand_id = :id AND status IN " + OPEN_CAMPAIGNS + " AND deleted_at IS NULL",
                    brand, "Finish or cancel your UGC campaigns in progress");
        }
        if (creator != null) {
            count(blockers, "bookings", "SELECT count(*) FROM booking_members m JOIN bookings b ON b.id = m.booking_id "
                    + "WHERE m.creator_id = :id AND m.invite_status IN ('INVITED', 'ACCEPTED') AND b.status IN " + ACTIVE_BOOKINGS
                    + " AND m.deleted_at IS NULL AND b.deleted_at IS NULL", creator, "Answer your invitations and finish your bookings in progress");
            count(blockers, "campaigns", "SELECT count(*) FROM campaign_creators c JOIN ugc_campaigns k ON k.id = c.campaign_id "
                    + "WHERE c.creator_id = :id AND c.status IN ('PENDING', 'ACCEPTED', 'DELIVERED') AND k.status NOT IN ('COMPLETED', 'CANCELLED') "
                    + "AND c.deleted_at IS NULL", creator, "Answer your campaign offers and finish your campaign deliveries");
            count(blockers, "funds", "SELECT count(*) FROM payment_splits WHERE creator_id = :id AND status = 'PENDING' AND deleted_at IS NULL",
                    creator, "Funds are still held in escrow for you");
            count(blockers, "agency", "SELECT count(*) FROM agency_members WHERE creator_id = :id AND status IN ('ACTIVE', 'INVITED') "
                    + "AND deleted_at IS NULL", creator, "Leave your agency (or answer its invitation) first");
            count(blockers, "agency_funds", "SELECT count(*) FROM booking_member_payout_shares f JOIN payment_splits s "
                    + "ON s.booking_member_id = f.booking_member_id WHERE f.creator_id = :id AND s.status = 'PENDING' "
                    + "AND s.deleted_at IS NULL AND f.deleted_at IS NULL", creator, "Your agency share of a booking is still held in escrow");
        }
        if (!blockers.isEmpty()) {
            throw new RuleViolationException("ACCOUNT_HAS_OPEN_OBLIGATIONS",
                    "The account cannot be erased while commitments are open: " + blockers.size() + " blocker(s)", blockers);
        }
    }

    private void count(List<Violation> blockers, String field, String sql, UUID id, String message) {
        Long n = jdbc.sql(sql).param("id", id).query(Long.class).single();
        if (n != null && n > 0) {
            blockers.add(new Violation(field, "OPEN_" + field.toUpperCase(), message + " (" + n + ")"));
        }
    }

    // ------------------------------------------------------------------ anonymisation

    private List<String> eraseCreator(UUID creator, Timestamp now) {
        List<String> keys = jdbc.sql("SELECT storage_key FROM creator_portfolio_items WHERE creator_id = :c AND deleted_at IS NULL")
                .param("c", creator).query(String.class).list();
        jdbc.sql("UPDATE creator_portfolio_items SET deleted_at = :now, updated_at = :now, title = NULL, description = NULL WHERE creator_id = :c AND deleted_at IS NULL")
                .param("now", now).param("c", creator).update();
        jdbc.sql("DELETE FROM creator_social_connections WHERE creator_id = :c").param("c", creator).update(); // jetons des réseaux
        jdbc.sql("DELETE FROM creator_availability WHERE creator_id = :c").param("c", creator).update();
        jdbc.sql("DELETE FROM creator_category_mapping WHERE creator_id = :c").param("c", creator).update();
        jdbc.sql("DELETE FROM creator_tag_mapping WHERE creator_id = :c").param("c", creator).update();
        jdbc.sql("DELETE FROM creator_score_history WHERE creator_id = :c").param("c", creator).update();
        jdbc.sql("DELETE FROM ai_prediction_logs WHERE creator_id = :c").param("c", creator).update();
        jdbc.sql("UPDATE ugc_creator_profiles SET handle = 'deleted', audience_geo = '{}'::jsonb, audience_age = '{}'::jsonb, "
                + "audience_gender = '{}'::jsonb, deleted_at = :now, updated_at = :now WHERE creator_id = :c").param("now", now).param("c", creator).update();
        // Adresse de livraison : jamais conservée ; le suivi du colis reste (il appartient à la marque qui a expédié).
        jdbc.sql("UPDATE ugc_shipping SET address = NULL, updated_at = :now WHERE campaign_creator_id IN "
                + "(SELECT id FROM campaign_creators WHERE creator_id = :c)").param("now", now).param("c", creator).update();
        jdbc.sql("UPDATE ugc_insights SET post_url = 'removed', updated_at = :now WHERE campaign_creator_id IN "
                + "(SELECT id FROM campaign_creators WHERE creator_id = :c)").param("now", now).param("c", creator).update();
        jdbc.sql("UPDATE creators SET display_name = 'Créateur supprimé', username = :username, bio = NULL, location = NULL, country = NULL, "
                + "portfolio_url = NULL, experience_years = NULL, is_available = FALSE, deleted_at = :now, updated_at = :now WHERE id = :c")
                .param("username", "deleted_" + creator.toString().replace("-", "").substring(0, 20)).param("now", now).param("c", creator).update();
        return keys;
    }

    /** @return les clés des pièces jointes de chat de l'utilisateur, à supprimer du stockage après validation */
    private List<String> eraseUser(UUID user, Timestamp now) {
        List<String> chatFiles = jdbc.sql("SELECT storage_key FROM files WHERE owner_id = :u AND purpose = 'CHAT' AND deleted_at IS NULL")
                .param("u", user).query(String.class).list();
        jdbc.sql("UPDATE files SET deleted_at = :now, updated_at = :now WHERE owner_id = :u AND purpose = 'CHAT' AND deleted_at IS NULL")
                .param("now", now).param("u", user).update();
        jdbc.sql("UPDATE messages SET content = NULL, file_url = NULL, storage_key = NULL, updated_at = :now WHERE sender_id = :u AND message_type <> 'SYSTEM'")
                .param("now", now).param("u", user).update();
        jdbc.sql("UPDATE reviews SET comment = NULL, updated_at = :now WHERE reviewer_id = :u").param("now", now).param("u", user).update();
        for (String table : List.of("notifications", "notification_preferences", "device_tokens", "login_events", "refresh_tokens", "auth_tokens",
                "idempotency_keys")) {
            jdbc.sql("DELETE FROM " + table + " WHERE user_id = :u").param("u", user).update();
        }
        // Le mot de passe devient un secret aléatoire que personne ne connaît ; l'e-mail ne désigne plus personne.
        jdbc.sql("UPDATE users SET email = :email, password_hash = :hash, first_name = NULL, last_name = NULL, phone = NULL, avatar_url = NULL, "
                + "email_verified = FALSE, status = 'DELETED', failed_login_attempts = 0, locked_until = NULL, deleted_at = :now, updated_at = :now "
                + "WHERE id = :u")
                .param("email", "deleted-" + user + "@deleted.invalid")
                .param("hash", encoder.encode(UUID.randomUUID().toString())) // BCrypt est limité à 72 octets)
                .param("now", now).param("u", user).update();
        return chatFiles;
    }

    /** Les fichiers du portfolio sont supprimés du stockage une fois la transaction validée (jamais avant : un échec les aurait perdus). */
    private void deleteObjects(List<String> keys) {
        keys.forEach(k -> {
            try {
                storage.delete(k);
            } catch (RuntimeException e) {
                log.warn("Could not delete the stored file {}: {}", k, e.getMessage());
            }
        });
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
