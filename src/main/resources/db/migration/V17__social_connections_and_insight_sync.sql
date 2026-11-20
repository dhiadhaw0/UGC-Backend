-- V17 : collecte automatique des insights par API des réseaux sociaux.
--   * creator_social_connections : l'autorisation donnée par un créateur à YouGC de lire les statistiques de ses publications
--     (jeton d'accès obtenu par l'application mobile avec le SDK du réseau). Les jetons sont CHIFFRÉS (AES-256-GCM, clé
--     ENCRYPTION_KEY) et ne sont jamais renvoyés par l'API ;
--   * paramètres de synchronisation modifiables sans déploiement : fréquence et durée de suivi d'une publication.

CREATE TABLE creator_social_connections (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id            UUID         NOT NULL REFERENCES creators (id),
    platform              VARCHAR(20)  NOT NULL CHECK (platform IN ('INSTAGRAM', 'TIKTOK', 'YOUTUBE')),
    access_token_enc      TEXT         NOT NULL,
    refresh_token_enc     TEXT,
    expires_at            TIMESTAMPTZ,
    status                VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'EXPIRED')),
    last_synced_at        TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at            TIMESTAMPTZ
);
-- une connexion active par créateur et par réseau
CREATE UNIQUE INDEX uq_creator_social_connections ON creator_social_connections (creator_id, platform) WHERE deleted_at IS NULL;

INSERT INTO platform_settings (key, value, description) VALUES
    ('insight_sync_hours', '24', 'Délai minimal (heures) entre deux relevés automatiques des statistiques d''une publication'),
    ('insight_sync_days',  '30', 'Durée (jours) pendant laquelle les statistiques d''une publication sont relevées automatiquement après son premier relevé');
