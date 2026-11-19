-- V10 : Groupe H — campagnes UGC multi-créateurs et logistique (spec sections 5 et 10, phase 7).
-- Ajouts par rapport à la spec (décisions à valider) :
--   * ugc_creator_profiles : pas de table de plateformes dans la spec -> CHECK (INSTAGRAM, TIKTOK, YOUTUBE) ;
--   * ugc_campaigns : target_countries, formats, ships_product, product_description, currency, activated_at, version ;
--   * campaign_creators : offer_queued_at, offer_expires_at, last_reminder_hours, version (offres en lot, expiration, rappels) ;
--   * ugc_deliverables : storage_key, media_type, size_bytes, reviewed_at, version ;
--   * ugc_campaign_status_history (historique des transitions, comme booking_status_history) ;
--   * payments.booking_id devient nullable + payments.ugc_campaign_id ; payment_splits.booking_member_id devient
--     nullable + payment_splits.campaign_creator_id (la spec prévoit « booking_member_id (ou campaign_creator_id) ») :
--     un paiement vise EXACTEMENT un booking ou une campagne, une part EXACTEMENT un membre ou un créateur de campagne ;
--   * ugc_insights est créée avec les analytics (phase 8).

CREATE TABLE ugc_creator_profiles (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id         UUID           NOT NULL REFERENCES creators (id),
    handle             VARCHAR(100)   NOT NULL,
    platform           VARCHAR(20)    NOT NULL CHECK (platform IN ('INSTAGRAM', 'TIKTOK', 'YOUTUBE')),
    tier               VARCHAR(10)    NOT NULL CHECK (tier IN ('NANO', 'MICRO', 'MID', 'MACRO', 'CELEB')),
    avg_views          BIGINT         NOT NULL DEFAULT 0 CHECK (avg_views >= 0),
    engagement_rate    NUMERIC(5, 4)  NOT NULL DEFAULT 0 CHECK (engagement_rate BETWEEN 0 AND 1),
    posting_frequency  NUMERIC(5, 2)  NOT NULL DEFAULT 0 CHECK (posting_frequency >= 0),
    audience_geo       JSONB          NOT NULL DEFAULT '{}'::jsonb,
    audience_age       JSONB          NOT NULL DEFAULT '{}'::jsonb,
    audience_gender    JSONB          NOT NULL DEFAULT '{}'::jsonb,
    performance_score  NUMERIC(5, 2)  NOT NULL DEFAULT 50 CHECK (performance_score BETWEEN 0 AND 100),
    reliability_score  NUMERIC(5, 2)  NOT NULL DEFAULT 100 CHECK (reliability_score BETWEEN 0 AND 100),
    acceptance_rate    NUMERIC(5, 4)  NOT NULL DEFAULT 1 CHECK (acceptance_rate BETWEEN 0 AND 1),
    delivery_time_days INT            CHECK (delivery_time_days IS NULL OR delivery_time_days > 0),
    price_per_video    NUMERIC(12, 2) NOT NULL CHECK (price_per_video >= 0),
    accepts_gifted     BOOLEAN        NOT NULL DEFAULT FALSE,
    accepts_paid       BOOLEAN        NOT NULL DEFAULT TRUE,
    last_synced_at     TIMESTAMPTZ,
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ,
    CONSTRAINT uq_ugc_creator_profiles_creator UNIQUE (creator_id)
);
CREATE INDEX idx_ugc_creator_profiles_tier ON ugc_creator_profiles (tier);
CREATE INDEX idx_ugc_creator_profiles_audience_geo ON ugc_creator_profiles USING GIN (audience_geo);

CREATE TABLE creator_categories (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name       VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_creator_categories_name UNIQUE (name)
);

CREATE TABLE creator_subcategories (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    category_id UUID         NOT NULL REFERENCES creator_categories (id),
    name        VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT uq_creator_subcategories UNIQUE (category_id, name)
);

CREATE TABLE creator_category_mapping (
    creator_id     UUID NOT NULL REFERENCES creators (id),
    category_id    UUID NOT NULL REFERENCES creator_categories (id),
    subcategory_id UUID REFERENCES creator_subcategories (id),
    PRIMARY KEY (creator_id, category_id)
);

CREATE TABLE creator_tags (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    type       VARCHAR(20)  NOT NULL CHECK (type IN ('STYLE', 'TONE', 'FORMAT', 'PERSONALITY')),
    value      VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_creator_tags UNIQUE (type, value)
);

CREATE TABLE creator_tag_mapping (
    creator_id UUID NOT NULL REFERENCES creators (id),
    tag_id     UUID NOT NULL REFERENCES creator_tags (id),
    PRIMARY KEY (creator_id, tag_id)
);

CREATE TABLE creator_score_history (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id        UUID          NOT NULL REFERENCES creators (id),
    reliability_score NUMERIC(5, 2) NOT NULL,
    performance_score NUMERIC(5, 2) NOT NULL,
    late_deliveries   INT           NOT NULL DEFAULT 0,
    declines          INT           NOT NULL DEFAULT 0,
    computed_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMPTZ
);
CREATE INDEX idx_creator_score_history ON creator_score_history (creator_id, computed_at);

CREATE TABLE ugc_campaigns (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id            UUID           NOT NULL REFERENCES brands (id),
    name                VARCHAR(200)   NOT NULL,
    objective           VARCHAR(20)    NOT NULL CHECK (objective IN
        ('AWARENESS', 'UGC_CREATION', 'CONVERSIONS', 'EVENT', 'PRODUCT_SEEDING')),
    product_type        VARCHAR(100)   NOT NULL,
    product_description TEXT,
    status              VARCHAR(20)    NOT NULL DEFAULT 'SETUP' CHECK (status IN
        ('SETUP', 'MATCHING', 'ACTIVE', 'REVIEWING', 'COMPLETED', 'CANCELLED')),
    target_reach        BIGINT         NOT NULL CHECK (target_reach >= 0),
    budget_total        NUMERIC(12, 2) NOT NULL CHECK (budget_total > 0),
    currency            CHAR(3)        NOT NULL DEFAULT 'EUR',
    expected_creators   INT            NOT NULL CHECK (expected_creators BETWEEN 3 AND 120),
    start_date          DATE,
    end_date            DATE,
    tone                VARCHAR(50),
    platforms           JSONB          NOT NULL DEFAULT '[]'::jsonb,
    target_countries    JSONB          NOT NULL DEFAULT '[]'::jsonb,
    formats             JSONB          NOT NULL DEFAULT '[]'::jsonb,
    ships_product       BOOLEAN        NOT NULL DEFAULT FALSE,
    activated_at        TIMESTAMPTZ,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT chk_ugc_campaigns_dates CHECK (start_date IS NULL OR end_date IS NULL OR start_date <= end_date)
);
CREATE INDEX idx_ugc_campaigns_brand_status ON ugc_campaigns (brand_id, status);

CREATE TABLE ugc_campaign_status_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_id UUID        NOT NULL REFERENCES ugc_campaigns (id),
    from_status VARCHAR(20),
    to_status   VARCHAR(20) NOT NULL,
    changed_by  UUID,
    reason      TEXT,
    changed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_ugc_campaign_status_history ON ugc_campaign_status_history (campaign_id, changed_at);

CREATE TABLE ugc_briefs (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_id    UUID        NOT NULL REFERENCES ugc_campaigns (id),
    generated_text TEXT        NOT NULL,
    tone           VARCHAR(50),
    guidelines     TEXT,
    deliverables   JSONB       NOT NULL DEFAULT '[]'::jsonb,
    generated_by   VARCHAR(10) NOT NULL CHECK (generated_by IN ('AI', 'MANUAL')),
    model_version  VARCHAR(50),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ,
    CONSTRAINT uq_ugc_briefs_campaign UNIQUE (campaign_id)
);

CREATE TABLE campaign_creators (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_id         UUID           NOT NULL REFERENCES ugc_campaigns (id),
    creator_id          UUID           NOT NULL REFERENCES creators (id),
    status              VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN
        ('PENDING', 'ACCEPTED', 'DECLINED', 'REPLACED', 'DELIVERED', 'PAID')),
    price               NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    estimated_views     BIGINT         NOT NULL DEFAULT 0 CHECK (estimated_views >= 0),
    brand_fit_score     NUMERIC(5, 4)  NOT NULL DEFAULT 0 CHECK (brand_fit_score BETWEEN 0 AND 1),
    delivery_deadline   TIMESTAMPTZ,
    offer_queued_at     TIMESTAMPTZ,
    offered_at          TIMESTAMPTZ,
    offer_expires_at    TIMESTAMPTZ,
    responded_at        TIMESTAMPTZ,
    replaced_by_id      UUID REFERENCES campaign_creators (id),
    last_reminder_hours INT,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT uq_campaign_creators UNIQUE (campaign_id, creator_id)
);
CREATE INDEX idx_campaign_creators_campaign_status ON campaign_creators (campaign_id, status);
CREATE INDEX idx_campaign_creators_creator_status ON campaign_creators (creator_id, status);
CREATE INDEX idx_campaign_creators_queue ON campaign_creators (offer_queued_at)
    WHERE offered_at IS NULL AND offer_queued_at IS NOT NULL;
CREATE INDEX idx_campaign_creators_offer_expiry ON campaign_creators (offer_expires_at)
    WHERE status = 'PENDING' AND offered_at IS NOT NULL;

CREATE TABLE ugc_deliverables (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_creator_id UUID         NOT NULL REFERENCES campaign_creators (id),
    type                VARCHAR(10)  NOT NULL CHECK (type IN ('DRAFT', 'FINAL', 'RAW')),
    file_url            VARCHAR(1000) NOT NULL,
    storage_key         VARCHAR(500) NOT NULL,
    media_type          VARCHAR(20)  NOT NULL CHECK (media_type IN ('IMAGE', 'VIDEO', 'AUDIO', 'DOCUMENT')),
    size_bytes          BIGINT       NOT NULL CHECK (size_bytes > 0),
    status              VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'REVISION', 'APPROVED')),
    revision_count      INT          NOT NULL DEFAULT 0 CHECK (revision_count >= 0),
    review_comment      TEXT,
    uploaded_at         TIMESTAMPTZ  NOT NULL,
    reviewed_at         TIMESTAMPTZ,
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ
);
CREATE INDEX idx_ugc_deliverables_cc ON ugc_deliverables (campaign_creator_id);
CREATE INDEX idx_ugc_deliverables_pending ON ugc_deliverables (status, uploaded_at) WHERE status = 'PENDING';
-- un seul DRAFT et un seul FINAL par créateur de campagne (renvoyés après une révision) ; plusieurs RAW possibles
CREATE UNIQUE INDEX uq_ugc_deliverables_slot ON ugc_deliverables (campaign_creator_id, type) WHERE type IN ('DRAFT', 'FINAL');
CREATE UNIQUE INDEX uq_ugc_deliverables_storage_key ON ugc_deliverables (storage_key);

CREATE TABLE ugc_shipping (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_creator_id UUID         NOT NULL REFERENCES campaign_creators (id),
    address             TEXT,                       -- chiffrée (AES-256-GCM, Base64) : jamais en clair en base
    carrier             VARCHAR(100),
    tracking_number     VARCHAR(100),
    status              VARCHAR(10)  NOT NULL DEFAULT 'TO_SHIP' CHECK (status IN
        ('TO_SHIP', 'SHIPPED', 'DELIVERED', 'RECEIVED', 'LOST')),
    shipped_at          TIMESTAMPTZ,
    received_at         TIMESTAMPTZ,
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT uq_ugc_shipping_cc UNIQUE (campaign_creator_id)
);

-- La clé étrangère annoncée en V7.
ALTER TABLE conversations ADD CONSTRAINT fk_conversations_ugc_campaign
    FOREIGN KEY (ugc_campaign_id) REFERENCES ugc_campaigns (id);

-- Escrow par créateur de campagne : un paiement vise exactement un booking OU une campagne.
ALTER TABLE payments ALTER COLUMN booking_id DROP NOT NULL;
ALTER TABLE payments ADD COLUMN ugc_campaign_id UUID REFERENCES ugc_campaigns (id);
ALTER TABLE payments ADD CONSTRAINT chk_payments_one_target CHECK ((booking_id IS NULL) <> (ugc_campaign_id IS NULL));
CREATE UNIQUE INDEX uq_payments_ugc_campaign_id ON payments (ugc_campaign_id)
    WHERE ugc_campaign_id IS NOT NULL AND status <> 'FAILED';

ALTER TABLE payment_splits ALTER COLUMN booking_member_id DROP NOT NULL;
ALTER TABLE payment_splits ADD COLUMN campaign_creator_id UUID REFERENCES campaign_creators (id);
ALTER TABLE payment_splits ADD CONSTRAINT chk_payment_splits_one_target
    CHECK ((booking_member_id IS NULL) <> (campaign_creator_id IS NULL));
CREATE UNIQUE INDEX uq_payment_splits_campaign_creator ON payment_splits (campaign_creator_id)
    WHERE campaign_creator_id IS NOT NULL;

-- Paramètres métier UGC (modifiables par l'admin, jamais en dur dans le code).
INSERT INTO platform_settings (key, value, description) VALUES
    ('ugc_min_creators',              '3',     'Nombre minimal de créateurs d''une campagne UGC'),
    ('ugc_max_creators',              '120',   'Nombre maximal de créateurs d''une campagne UGC'),
    ('ugc_delivery_days',             '14',    'Délai de livraison d''un créateur de campagne (jours), compté depuis la réception du produit ou l''activation'),
    ('ugc_default_price_per_video',   '150',   'Prix moyen d''une vidéo UGC (EUR) quand aucun profil ne permet d''estimer le coût d''une campagne'),
    ('ugc_default_avg_views',         '20000', 'Vues moyennes d''une vidéo UGC quand aucun profil ne permet d''estimer le reach'),
    ('ugc_shortlist_buffer_percent',  '30',    'Marge de créateurs supplémentaires proposés dans la shortlist, pour les remplacements (%)');

-- Taxonomie de départ (modifiable par l'admin en base).
INSERT INTO creator_categories (name) VALUES
    ('Beauty'), ('Fashion'), ('Food'), ('Fitness'), ('Tech'), ('Travel'), ('Lifestyle'), ('Gaming'), ('Home');
INSERT INTO creator_subcategories (category_id, name)
    SELECT c.id, s.name FROM creator_categories c JOIN (VALUES
        ('Beauty', 'Skincare'), ('Beauty', 'Makeup'), ('Fashion', 'Streetwear'), ('Fashion', 'Luxury'),
        ('Food', 'Recipes'), ('Fitness', 'Yoga'), ('Tech', 'Gadgets'), ('Travel', 'City trips')
    ) AS s(category, name) ON s.category = c.name;
INSERT INTO creator_tags (type, value) VALUES
    ('STYLE', 'Minimalist'), ('STYLE', 'Colorful'), ('STYLE', 'Cinematic'), ('STYLE', 'Raw'),
    ('TONE', 'Fun'), ('TONE', 'Professional'), ('TONE', 'Authentic'), ('TONE', 'Luxury'),
    ('FORMAT', 'Unboxing'), ('FORMAT', 'Tutorial'), ('FORMAT', 'Review'), ('FORMAT', 'Testimonial'),
    ('PERSONALITY', 'Energetic'), ('PERSONALITY', 'Calm'), ('PERSONALITY', 'Funny');
