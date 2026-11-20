-- V12 : durcissement (phase 9).
--   * shedlock : verrou distribué des tâches planifiées. Colonnes TIMESTAMP (et non TIMESTAMPTZ) : c'est le schéma
--     de la bibliothèque, qui compare à l'horloge de la base en UTC (exception assumée à la convention du projet) ;
--   * durées de conservation des données personnelles et techniques, modifiables dans platform_settings ;
--   * index manquants sur des clés étrangères (voir le test IndexAuditIT, qui interdit toute clé étrangère sans index).

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

INSERT INTO platform_settings (key, value, description) VALUES
    ('retention_tokens_days',         '30',  'Conservation des jetons de session et de vérification expirés (jours) avant suppression'),
    ('retention_login_events_days',   '365', 'Conservation de l''historique de connexion (adresse IP, navigateur) en jours'),
    ('retention_notifications_days',  '180', 'Conservation des notifications in-app en jours'),
    ('retention_device_days',         '180', 'Un appareil push non vu depuis ce délai (jours) est oublié'),
    ('retention_idempotency_days',    '30',  'Conservation des clés d''idempotence (et de leur réponse) en jours'),
    ('retention_ai_logs_days',        '730', 'Conservation du journal des prédictions IA en jours (jeu d''entraînement du modèle)'),
    ('retention_stripe_events_days',  '90',  'Conservation des événements Stripe reçus en jours (Stripe ne rejoue pas au-delà de quelques jours)');

-- Index manquants sur des clés étrangères (relevés par IndexAuditIT) : jointures et effacements sans parcours complet.
CREATE INDEX idx_ai_prediction_logs_creator ON ai_prediction_logs (creator_id) WHERE creator_id IS NOT NULL;
CREATE INDEX idx_booking_members_replaced_by ON booking_members (replaced_by_member_id) WHERE replaced_by_member_id IS NOT NULL;
CREATE INDEX idx_campaign_creators_replaced_by ON campaign_creators (replaced_by_id) WHERE replaced_by_id IS NOT NULL;
CREATE INDEX idx_campaign_proposals_size ON campaign_proposals (campaign_size_id);
CREATE INDEX idx_conversations_ugc_campaign ON conversations (ugc_campaign_id) WHERE ugc_campaign_id IS NOT NULL;
CREATE INDEX idx_creator_category_mapping_category ON creator_category_mapping (category_id);
CREATE INDEX idx_creator_category_mapping_subcategory ON creator_category_mapping (subcategory_id) WHERE subcategory_id IS NOT NULL;
CREATE INDEX idx_creator_tag_mapping_tag ON creator_tag_mapping (tag_id);
CREATE INDEX idx_deliveries_creator ON deliveries (creator_id);
CREATE INDEX idx_disputes_opened_by ON disputes (opened_by);
CREATE INDEX idx_disputes_resolved_by ON disputes (resolved_by) WHERE resolved_by IS NOT NULL;
CREATE INDEX idx_messages_sender ON messages (sender_id) WHERE sender_id IS NOT NULL;
CREATE INDEX idx_payment_splits_creator ON payment_splits (creator_id);
CREATE INDEX idx_reviews_reviewer ON reviews (reviewer_id);
