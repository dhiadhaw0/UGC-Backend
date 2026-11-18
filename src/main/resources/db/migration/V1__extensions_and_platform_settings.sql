-- V1 : extensions PostgreSQL et table de configuration des paramètres métier (spec sections 5 et 10).

CREATE EXTENSION IF NOT EXISTS pgcrypto;  -- gen_random_uuid(), chiffrement de colonnes (adresses, RGPD)
CREATE EXTENSION IF NOT EXISTS citext;    -- e-mail unique insensible à la casse (users.email)
CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- recherche plein texte approximative (créateurs)

-- Paramètres modifiables par l'admin ; jamais de valeur métier en dur dans le code (règle 8).
CREATE TABLE platform_settings (
    key         VARCHAR(100) PRIMARY KEY,
    value       VARCHAR(500) NOT NULL,
    description VARCHAR(500),
    updated_by  UUID,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO platform_settings (key, value, description) VALUES
    ('invite_expiry_hours',                 '48',  'Délai d''acceptation d''une invitation (heures) ; passé ce délai : EXPIRED et remplacement proposé'),
    ('max_revisions_per_deliverable',       '2',   'Révisions incluses par livrable ; au-delà, négociation ou litige'),
    ('auto_approve_days',                   '7',   'Jours sans réponse de la marque avant approbation automatique et libération des fonds'),
    ('platform_fee_percent',                '15',  'Commission de la plateforme (% du montant), retenue lors de la libération (à décider)'),
    ('cancellation_processing_fee_percent', '0',   'Frais de traitement retenus lors d''une annulation après paiement (% ; règle à définir avec un avocat)'),
    ('deadline_reminder_hours',             '48,24', 'Rappels de deadline envoyés au créateur, en heures avant l''échéance (liste séparée par des virgules)'),
    ('login_max_failed_attempts',           '5',   'Échecs de connexion consécutifs avant verrouillage du compte'),
    ('login_lock_minutes',                  '15',  'Durée du verrouillage du compte après trop d''échecs (minutes)'),
    ('bulk_offers_per_minute',              '50',  'Cadence d''envoi des offres en masse UGC (offres par minute)');
