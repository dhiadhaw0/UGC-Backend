-- V4 : Groupe B — Référentiel (catalogue de production, tailles de campagne, fourchettes de tarifs) + données de départ.
-- Les valeurs de départ sont des paramètres métier validés par le propriétaire ; l'admin pourra les modifier.

CREATE TABLE production_types (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(100) NOT NULL,
    category    VARCHAR(30)  NOT NULL CHECK (category IN
        ('PHOTO_PRODUCTION', 'VIDEO_PRODUCTION', 'PODCAST_INTERVIEW', 'UGC_CONTENT', 'EVENT_COVERAGE', 'CAMPAIGN_PRODUCTION')),
    complexity  VARCHAR(20)  NOT NULL CHECK (complexity IN ('SIMPLE', 'STANDARD', 'ADVANCED')),
    description TEXT,
    is_campaign BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_production_types_name ON production_types (name);

CREATE TABLE production_type_booking_modes (
    production_type_id UUID        NOT NULL REFERENCES production_types (id),
    booking_mode       VARCHAR(20) NOT NULL CHECK (booking_mode IN ('BUILD', 'SUGGEST', 'CURATED')),
    PRIMARY KEY (production_type_id, booking_mode)
);

CREATE TABLE production_type_default_roles (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    production_type_id UUID        NOT NULL REFERENCES production_types (id),
    role               VARCHAR(20) NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    is_required        BOOLEAN     NOT NULL DEFAULT TRUE,
    quantity           INT         NOT NULL DEFAULT 1 CHECK (quantity > 0),
    UNIQUE (production_type_id, role)
);
CREATE INDEX idx_ptdr_production_type_id ON production_type_default_roles (production_type_id);

CREATE TABLE campaign_sizes (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    size       VARCHAR(1)     NOT NULL CHECK (size IN ('S', 'M', 'L')),
    min_budget NUMERIC(12, 2) NOT NULL CHECK (min_budget >= 0),
    max_budget NUMERIC(12, 2) NOT NULL,
    min_photos INT            NOT NULL DEFAULT 0,
    max_photos INT            NOT NULL DEFAULT 0,
    min_videos INT            NOT NULL DEFAULT 0,
    max_videos INT            NOT NULL DEFAULT 0,
    description TEXT,
    currency   CHAR(3)        NOT NULL DEFAULT 'EUR',
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT chk_campaign_sizes_budget CHECK (max_budget >= min_budget)
);
CREATE UNIQUE INDEX uq_campaign_sizes_size ON campaign_sizes (size);

CREATE TABLE campaign_size_roles (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_size_id UUID        NOT NULL REFERENCES campaign_sizes (id),
    role             VARCHAR(20) NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    quantity         INT         NOT NULL DEFAULT 1 CHECK (quantity > 0),
    UNIQUE (campaign_size_id, role)
);
CREATE INDEX idx_campaign_size_roles_size_id ON campaign_size_roles (campaign_size_id);

CREATE TABLE rate_ranges (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    role        VARCHAR(20)    NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    budget_tier VARCHAR(20)    NOT NULL CHECK (budget_tier IN ('BUDGET_FRIENDLY', 'STANDARD', 'PREMIUM')),
    min_rate    NUMERIC(12, 2) NOT NULL CHECK (min_rate >= 0),
    max_rate    NUMERIC(12, 2) NOT NULL,
    currency    CHAR(3)        NOT NULL DEFAULT 'EUR',
    created_at  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT chk_rate_ranges_bounds CHECK (max_rate >= min_rate),
    CONSTRAINT uq_rate_ranges_role_tier UNIQUE (role, budget_tier)
);

-- ---------- Données de départ ----------

INSERT INTO production_types (name, category, complexity, description, is_campaign) VALUES
    ('Portrait / Headshot',        'PHOTO_PRODUCTION',   'SIMPLE',   'Portraits et photos de profil professionnelles', FALSE),
    ('Fashion Lookbook',           'PHOTO_PRODUCTION',   'STANDARD', 'Série mode pour lookbook ou catalogue', FALSE),
    ('Product Photoshoot',         'PHOTO_PRODUCTION',   'STANDARD', 'Photographie de produits pour e-commerce et réseaux', FALSE),
    ('Editorial Campaign Shoot',   'PHOTO_PRODUCTION',   'ADVANCED', 'Shooting éditorial ou de campagne avec direction artistique', FALSE),
    ('Social Reel',                'VIDEO_PRODUCTION',   'SIMPLE',   'Vidéo courte verticale pour les réseaux sociaux', FALSE),
    ('Brand Film',                 'VIDEO_PRODUCTION',   'ADVANCED', 'Film de marque ou publicité', FALSE),
    ('Music Video',                'VIDEO_PRODUCTION',   'ADVANCED', 'Clip musical', FALSE),
    ('Podcast Episode',            'PODCAST_INTERVIEW',  'SIMPLE',   'Enregistrement et montage d''un épisode de podcast', FALSE),
    ('Video Interview',            'PODCAST_INTERVIEW',  'STANDARD', 'Interview filmée, plusieurs caméras et son', FALSE),
    ('UGC Video',                  'UGC_CONTENT',        'SIMPLE',   'Vidéo de contenu généré par un créateur (style authentique)', FALSE),
    ('UGC Photo Pack',             'UGC_CONTENT',        'SIMPLE',   'Pack de photos de contenu généré par un créateur', FALSE),
    ('Event Coverage',             'EVENT_COVERAGE',     'STANDARD', 'Couverture photo/vidéo d''un événement', FALSE),
    ('Campaign Production',        'CAMPAIGN_PRODUCTION','ADVANCED', 'Production de campagne dimensionnée S, M ou L', TRUE),
    ('Multi-channel Campaign',     'CAMPAIGN_PRODUCTION','ADVANCED', 'Campagne multi-canal mêlant production et contenus UGC', TRUE);

-- Modes de réservation : toutes les productions classiques acceptent BUILD / SUGGEST / CURATED ;
-- les campagnes se réservent par propositions (SUGGEST / CURATED).
INSERT INTO production_type_booking_modes (production_type_id, booking_mode)
SELECT pt.id, m.mode
FROM production_types pt
JOIN (VALUES ('BUILD'), ('SUGGEST'), ('CURATED')) AS m(mode) ON (NOT pt.is_campaign OR m.mode <> 'BUILD');

INSERT INTO production_type_default_roles (production_type_id, role, is_required, quantity)
SELECT pt.id, v.role, v.is_required, v.quantity
FROM (VALUES
    ('Portrait / Headshot', 'PHOTOGRAPHER', TRUE, 1), ('Portrait / Headshot', 'MUA', FALSE, 1),
    ('Fashion Lookbook', 'PHOTOGRAPHER', TRUE, 1), ('Fashion Lookbook', 'MODEL', TRUE, 2),
    ('Fashion Lookbook', 'MUA', TRUE, 1), ('Fashion Lookbook', 'STYLIST', TRUE, 1),
    ('Product Photoshoot', 'PHOTOGRAPHER', TRUE, 1), ('Product Photoshoot', 'STYLIST', FALSE, 1),
    ('Editorial Campaign Shoot', 'PHOTOGRAPHER', TRUE, 1), ('Editorial Campaign Shoot', 'MODEL', TRUE, 2),
    ('Editorial Campaign Shoot', 'MUA', TRUE, 1), ('Editorial Campaign Shoot', 'STYLIST', TRUE, 1),
    ('Editorial Campaign Shoot', 'DA', TRUE, 1),
    ('Social Reel', 'VIDEOGRAPHER', TRUE, 1), ('Social Reel', 'EDITOR', FALSE, 1),
    ('Brand Film', 'VIDEOGRAPHER', TRUE, 2), ('Brand Film', 'PRODUCER', TRUE, 1), ('Brand Film', 'DA', TRUE, 1),
    ('Brand Film', 'AUDIO', TRUE, 1), ('Brand Film', 'EDITOR', TRUE, 1),
    ('Music Video', 'VIDEOGRAPHER', TRUE, 2), ('Music Video', 'PRODUCER', TRUE, 1), ('Music Video', 'DA', TRUE, 1),
    ('Music Video', 'EDITOR', TRUE, 1),
    ('Podcast Episode', 'AUDIO', TRUE, 1), ('Podcast Episode', 'EDITOR', FALSE, 1),
    ('Video Interview', 'VIDEOGRAPHER', TRUE, 1), ('Video Interview', 'AUDIO', TRUE, 1),
    ('UGC Video', 'UGC_CREATOR', TRUE, 1),
    ('UGC Photo Pack', 'UGC_CREATOR', TRUE, 1),
    ('Event Coverage', 'PHOTOGRAPHER', TRUE, 1), ('Event Coverage', 'VIDEOGRAPHER', FALSE, 1),
    ('Campaign Production', 'PHOTOGRAPHER', TRUE, 1), ('Campaign Production', 'VIDEOGRAPHER', TRUE, 1),
    ('Campaign Production', 'PRODUCER', TRUE, 1),
    ('Multi-channel Campaign', 'PHOTOGRAPHER', TRUE, 1), ('Multi-channel Campaign', 'VIDEOGRAPHER', TRUE, 1),
    ('Multi-channel Campaign', 'UGC_CREATOR', TRUE, 2), ('Multi-channel Campaign', 'PRODUCER', TRUE, 1)
) AS v(name, role, is_required, quantity)
JOIN production_types pt ON pt.name = v.name;

-- Tailles de campagne (spec M07) : S 1 000–2 500 €, M 3 500–8 000 €, L 10 000–25 000 € et plus (pas de plafond pour L).
INSERT INTO campaign_sizes (size, min_budget, max_budget, min_photos, max_photos, min_videos, max_videos, description) VALUES
    ('S',  1000.00,  2500.00,  5, 10, 0,  1, 'Petite campagne : mini-équipe, quelques visuels'),
    ('M',  3500.00,  8000.00, 15, 30, 2,  4, 'Campagne moyenne : équipe complète, photos et vidéos'),
    ('L', 10000.00, 25000.00, 40, 80, 5, 10, 'Grande campagne : équipe étendue, production avancée');

INSERT INTO campaign_size_roles (campaign_size_id, role, quantity)
SELECT cs.id, v.role, v.quantity
FROM (VALUES
    ('S', 'PHOTOGRAPHER', 1), ('S', 'MODEL', 1),
    ('M', 'PHOTOGRAPHER', 1), ('M', 'VIDEOGRAPHER', 1), ('M', 'MODEL', 2), ('M', 'MUA', 1), ('M', 'STYLIST', 1),
    ('L', 'PHOTOGRAPHER', 2), ('L', 'VIDEOGRAPHER', 2), ('L', 'MODEL', 3), ('L', 'MUA', 2), ('L', 'STYLIST', 1),
    ('L', 'DA', 1), ('L', 'PRODUCER', 1)
) AS v(size, role, quantity)
JOIN campaign_sizes cs ON cs.size = v.size;

-- Fourchettes de tarifs par rôle et par palier (EUR par mission).
INSERT INTO rate_ranges (role, budget_tier, min_rate, max_rate) VALUES
    ('PHOTOGRAPHER', 'BUDGET_FRIENDLY', 150, 350),  ('PHOTOGRAPHER', 'STANDARD', 350, 700),  ('PHOTOGRAPHER', 'PREMIUM', 700, 1500),
    ('VIDEOGRAPHER', 'BUDGET_FRIENDLY', 200, 400),  ('VIDEOGRAPHER', 'STANDARD', 400, 900),  ('VIDEOGRAPHER', 'PREMIUM', 900, 2000),
    ('MODEL',        'BUDGET_FRIENDLY',  80, 200),  ('MODEL',        'STANDARD', 200, 500),  ('MODEL',        'PREMIUM', 500, 1500),
    ('MUA',          'BUDGET_FRIENDLY',  80, 150),  ('MUA',          'STANDARD', 150, 300),  ('MUA',          'PREMIUM', 300,  600),
    ('STYLIST',      'BUDGET_FRIENDLY', 100, 200),  ('STYLIST',      'STANDARD', 200, 400),  ('STYLIST',      'PREMIUM', 400,  900),
    ('DA',           'BUDGET_FRIENDLY', 150, 300),  ('DA',           'STANDARD', 300, 600),  ('DA',           'PREMIUM', 600, 1200),
    ('AUDIO',        'BUDGET_FRIENDLY', 100, 250),  ('AUDIO',        'STANDARD', 250, 500),  ('AUDIO',        'PREMIUM', 500, 1000),
    ('EDITOR',       'BUDGET_FRIENDLY', 100, 250),  ('EDITOR',       'STANDARD', 250, 500),  ('EDITOR',       'PREMIUM', 500, 1100),
    ('PRODUCER',     'BUDGET_FRIENDLY', 200, 400),  ('PRODUCER',     'STANDARD', 400, 800),  ('PRODUCER',     'PREMIUM', 800, 1800),
    ('UGC_CREATOR',  'BUDGET_FRIENDLY',  50, 150),  ('UGC_CREATOR',  'STANDARD', 150, 400),  ('UGC_CREATOR',  'PREMIUM', 400, 1000),
    ('STUDIO',       'BUDGET_FRIENDLY', 150, 300),  ('STUDIO',       'STANDARD', 300, 700),  ('STUDIO',       'PREMIUM', 700, 1500);
