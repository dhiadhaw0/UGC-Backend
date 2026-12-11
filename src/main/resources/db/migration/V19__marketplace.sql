-- V19 : place de marché de services (missions ouvertes + candidatures, services au forfait, devis sur mesure).
--
-- Les trois parcours aboutissent à la même chose : une réservation directe (un seul créateur, déjà d'accord sur le
-- prix). Le séquestre, la livraison, le chat, les avis et les litiges existants s'appliquent donc sans changement.
--   * bookings : brief_id et booking_mode deviennent facultatifs (une réservation directe n'a ni brief ni mode) ; titre,
--     délai en jours et origine (BRIEF / JOB / GIG / QUOTE) ;
--   * job_posts / job_applications : missions publiées par une marque, candidatures des créateurs ;
--   * gigs / gig_packages / gig_orders : services au forfait d'un créateur (jusqu'à 3 formules) et commandes ;
--   * quotes : demande de devis d'une marque à un créateur, offre du créateur ; la négociation passe par une
--     conversation (conversations.quote_id) ouverte avant toute réservation.
-- Argent : NUMERIC(12,2). Devise : EUR seulement (liste blanche contrôlée par le service, la colonne reste libre).

-- ---------------------------------------------------------------- bookings
ALTER TABLE bookings ALTER COLUMN brief_id DROP NOT NULL;
ALTER TABLE bookings ALTER COLUMN booking_mode DROP NOT NULL;
ALTER TABLE bookings DROP CONSTRAINT chk_bookings_one_source;
ALTER TABLE bookings ADD COLUMN title         VARCHAR(160);
ALTER TABLE bookings ADD COLUMN delivery_days INT CHECK (delivery_days IS NULL OR delivery_days BETWEEN 1 AND 365);
ALTER TABLE bookings ADD COLUMN source_type   VARCHAR(10) NOT NULL DEFAULT 'BRIEF'
    CHECK (source_type IN ('BRIEF', 'JOB', 'GIG', 'QUOTE'));
ALTER TABLE bookings ADD COLUMN source_id     UUID;
-- une réservation vient soit d'un brief (équipe OU proposition de campagne, avec son mode), soit d'une mission, d'un
-- service ou d'un devis (un seul créateur : ni brief, ni mode, ni équipe)
ALTER TABLE bookings ADD CONSTRAINT chk_bookings_one_source CHECK (
    (source_type = 'BRIEF' AND brief_id IS NOT NULL AND booking_mode IS NOT NULL
        AND (suggested_team_id IS NOT NULL) <> (campaign_proposal_id IS NOT NULL))
    OR (source_type <> 'BRIEF' AND brief_id IS NULL AND booking_mode IS NULL AND source_id IS NOT NULL
        AND suggested_team_id IS NULL AND campaign_proposal_id IS NULL));
-- une candidature, une commande ou un devis ne donne jamais deux réservations
CREATE UNIQUE INDEX uq_bookings_source ON bookings (source_type, source_id) WHERE source_id IS NOT NULL;

-- ---------------------------------------------------------------- missions
CREATE TABLE job_posts (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id            UUID           NOT NULL REFERENCES brands (id),
    title               VARCHAR(160)   NOT NULL,
    description         TEXT           NOT NULL,
    required_role       VARCHAR(20) CHECK (required_role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    category            VARCHAR(30) CHECK (category IN
        ('PHOTO_PRODUCTION', 'VIDEO_PRODUCTION', 'PODCAST_INTERVIEW', 'UGC_CONTENT', 'EVENT_COVERAGE', 'CAMPAIGN_PRODUCTION')),
    budget_min          NUMERIC(12, 2) CHECK (budget_min IS NULL OR budget_min >= 0),
    budget_max          NUMERIC(12, 2) CHECK (budget_max IS NULL OR budget_max >= 0),
    currency            CHAR(3)        NOT NULL DEFAULT 'EUR',
    location            VARCHAR(120),
    remote              BOOLEAN        NOT NULL DEFAULT TRUE,
    apply_until         DATE,
    due_date            DATE,
    status              VARCHAR(12)    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED', 'FILLED', 'CANCELLED')),
    hired_application_id UUID,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT chk_job_budget CHECK (budget_min IS NULL OR budget_max IS NULL OR budget_min <= budget_max)
);
CREATE INDEX idx_job_posts_brand ON job_posts (brand_id, status);
CREATE INDEX idx_job_posts_open ON job_posts (status, created_at DESC);
CREATE INDEX idx_job_posts_title_trgm ON job_posts USING gin (title gin_trgm_ops);

CREATE TABLE job_applications (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id        UUID           NOT NULL REFERENCES job_posts (id),
    creator_id    UUID           NOT NULL REFERENCES creators (id),
    price         NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    currency      CHAR(3)        NOT NULL DEFAULT 'EUR',
    delivery_days INT            NOT NULL CHECK (delivery_days BETWEEN 1 AND 365),
    message       TEXT           NOT NULL,
    status        VARCHAR(12)    NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN
        ('SUBMITTED', 'SHORTLISTED', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    booking_id    UUID REFERENCES bookings (id),
    version       BIGINT         NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at    TIMESTAMPTZ,
    CONSTRAINT uq_job_applications UNIQUE (job_id, creator_id)
);
CREATE INDEX idx_job_applications_creator ON job_applications (creator_id, status);
CREATE INDEX idx_job_applications_booking ON job_applications (booking_id);

-- ---------------------------------------------------------------- services au forfait
CREATE TABLE gigs (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id  UUID         NOT NULL REFERENCES creators (id),
    title       VARCHAR(160) NOT NULL,
    description TEXT         NOT NULL,
    role        VARCHAR(20)  NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    category    VARCHAR(30) CHECK (category IN
        ('PHOTO_PRODUCTION', 'VIDEO_PRODUCTION', 'PODCAST_INTERVIEW', 'UGC_CONTENT', 'EVENT_COVERAGE', 'CAMPAIGN_PRODUCTION')),
    status      VARCHAR(10)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ARCHIVED')),
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_gigs_creator ON gigs (creator_id, status);
CREATE INDEX idx_gigs_browse ON gigs (status, role);
CREATE INDEX idx_gigs_title_trgm ON gigs USING gin (title gin_trgm_ops);

CREATE TABLE gig_packages (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    gig_id        UUID           NOT NULL REFERENCES gigs (id),
    tier          VARCHAR(10)    NOT NULL CHECK (tier IN ('BASIC', 'STANDARD', 'PREMIUM')),
    name          VARCHAR(80)    NOT NULL,
    description   VARCHAR(1000)  NOT NULL,
    price         NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    currency      CHAR(3)        NOT NULL DEFAULT 'EUR',
    delivery_days INT            NOT NULL CHECK (delivery_days BETWEEN 1 AND 365),
    revisions     INT            NOT NULL DEFAULT 1 CHECK (revisions BETWEEN 0 AND 10),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at    TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_gig_packages ON gig_packages (gig_id, tier) WHERE deleted_at IS NULL;

CREATE TABLE gig_orders (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    gig_id        UUID           NOT NULL REFERENCES gigs (id),
    package_id    UUID           NOT NULL REFERENCES gig_packages (id),
    brand_id      UUID           NOT NULL REFERENCES brands (id),
    creator_id    UUID           NOT NULL REFERENCES creators (id),
    booking_id    UUID REFERENCES bookings (id),
    price         NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    currency      CHAR(3)        NOT NULL DEFAULT 'EUR',
    delivery_days INT            NOT NULL,
    requirements  TEXT,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at    TIMESTAMPTZ
);
CREATE INDEX idx_gig_orders_gig ON gig_orders (gig_id);
CREATE INDEX idx_gig_orders_package ON gig_orders (package_id);
CREATE INDEX idx_gig_orders_brand ON gig_orders (brand_id);
CREATE INDEX idx_gig_orders_creator ON gig_orders (creator_id);
CREATE INDEX idx_gig_orders_booking ON gig_orders (booking_id);

-- ---------------------------------------------------------------- devis
CREATE TABLE quotes (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id         UUID           NOT NULL REFERENCES brands (id),
    creator_id       UUID           NOT NULL REFERENCES creators (id),
    title            VARCHAR(160)   NOT NULL,
    description      TEXT           NOT NULL,
    budget_hint      NUMERIC(12, 2) CHECK (budget_hint IS NULL OR budget_hint > 0),
    status           VARCHAR(10)    NOT NULL DEFAULT 'REQUESTED' CHECK (status IN
        ('REQUESTED', 'OFFERED', 'ACCEPTED', 'DECLINED', 'WITHDRAWN', 'EXPIRED')),
    price            NUMERIC(12, 2) CHECK (price IS NULL OR price > 0),
    currency         CHAR(3)        NOT NULL DEFAULT 'EUR',
    delivery_days    INT CHECK (delivery_days IS NULL OR delivery_days BETWEEN 1 AND 365),
    offer_message    TEXT,
    offer_expires_at TIMESTAMPTZ,
    booking_id       UUID REFERENCES bookings (id),
    version          BIGINT         NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at       TIMESTAMPTZ
);
CREATE INDEX idx_quotes_brand ON quotes (brand_id, status);
CREATE INDEX idx_quotes_creator ON quotes (creator_id, status);
CREATE INDEX idx_quotes_booking ON quotes (booking_id);

-- la conversation d'un devis : un troisième parent possible (booking, campagne UGC ou devis)
ALTER TABLE conversations ADD COLUMN quote_id UUID REFERENCES quotes (id);
ALTER TABLE conversations DROP CONSTRAINT chk_conversations_one_parent;
ALTER TABLE conversations ADD CONSTRAINT chk_conversations_one_parent CHECK (
    (booking_id IS NOT NULL)::int + (ugc_campaign_id IS NOT NULL)::int + (quote_id IS NOT NULL)::int = 1);
CREATE UNIQUE INDEX uq_conversations_quote ON conversations (quote_id) WHERE quote_id IS NOT NULL;
