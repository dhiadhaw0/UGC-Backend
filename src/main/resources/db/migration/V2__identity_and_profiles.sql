-- V2 : Groupe A — Identité et profils (spec section 5).
-- Règles communes : id UUID, created_at/updated_at TIMESTAMPTZ, deleted_at (pas d'effacement physique),
-- énumérations en VARCHAR + CHECK, montants NUMERIC(12,2) + currency CHAR(3).

CREATE TABLE users (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email                 VARCHAR(320) NOT NULL,
    password_hash         VARCHAR(100) NOT NULL,
    user_type             VARCHAR(20)  NOT NULL CHECK (user_type IN ('BRAND', 'CREATOR', 'ADMIN')),
    first_name            VARCHAR(100),
    last_name             VARCHAR(100),
    phone                 VARCHAR(30),
    avatar_url            VARCHAR(500),
    email_verified        BOOLEAN      NOT NULL DEFAULT FALSE,
    status                VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    failed_login_attempts INT          NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    last_login_at         TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at            TIMESTAMPTZ
);
-- e-mail unique insensible à la casse
CREATE UNIQUE INDEX uq_users_email_lower ON users (lower(email));

CREATE TABLE refresh_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         NOT NULL REFERENCES users (id),
    token_hash VARCHAR(64)  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL,
    revoked_at TIMESTAMPTZ,
    user_agent VARCHAR(300),
    ip         VARCHAR(64),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_refresh_tokens_token_hash ON refresh_tokens (token_hash);
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);

CREATE TABLE auth_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users (id),
    type       VARCHAR(20) NOT NULL CHECK (type IN ('EMAIL_VERIFY', 'PASSWORD_RESET')),
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_auth_tokens_token_hash ON auth_tokens (token_hash);
CREATE INDEX idx_auth_tokens_user_id ON auth_tokens (user_id);

-- Journal des connexions (M01). Ajout par rapport à la liste des tables de la spec.
CREATE TABLE login_events (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID REFERENCES users (id),
    email      VARCHAR(320) NOT NULL,
    success    BOOLEAN      NOT NULL,
    reason     VARCHAR(40),
    ip         VARCHAR(64),
    user_agent VARCHAR(300),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE INDEX idx_login_events_user_id ON login_events (user_id, created_at DESC);

CREATE TABLE brands (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID         NOT NULL REFERENCES users (id),
    company_name   VARCHAR(200) NOT NULL,
    industry       VARCHAR(100),
    website        VARCHAR(300),
    description    TEXT,
    logo_url       VARCHAR(500),
    location       VARCHAR(200),
    target_geo     JSONB,
    target_age     JSONB,
    target_gender  JSONB,
    default_budget NUMERIC(12, 2) CHECK (default_budget IS NULL OR default_budget >= 0),
    currency       CHAR(3)      NOT NULL DEFAULT 'EUR',
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_brands_user_id ON brands (user_id);

CREATE TABLE creators (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID         NOT NULL REFERENCES users (id),
    display_name        VARCHAR(100) NOT NULL,
    username            VARCHAR(40)  NOT NULL,
    bio                 TEXT,
    primary_role        VARCHAR(20)  NOT NULL CHECK (primary_role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    location            VARCHAR(200),
    country             VARCHAR(2),
    budget_tier         VARCHAR(20) CHECK (budget_tier IN ('BUDGET_FRIENDLY', 'STANDARD', 'PREMIUM')),
    rate_min            NUMERIC(12, 2) CHECK (rate_min IS NULL OR rate_min >= 0),
    rate_max            NUMERIC(12, 2) CHECK (rate_max IS NULL OR rate_max >= 0),
    currency            CHAR(3)      NOT NULL DEFAULT 'EUR',
    is_available        BOOLEAN      NOT NULL DEFAULT TRUE,
    portfolio_url       VARCHAR(500),
    experience_years    INT CHECK (experience_years IS NULL OR experience_years >= 0),
    verification_status VARCHAR(20)  NOT NULL DEFAULT 'PENDING' CHECK (verification_status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    rating_avg          NUMERIC(3, 2) NOT NULL DEFAULT 0,
    rating_count        INT          NOT NULL DEFAULT 0,
    tier                VARCHAR(10) CHECK (tier IN ('NANO', 'MICRO', 'MID', 'MACRO', 'CELEB')),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT chk_creators_rate_range CHECK (rate_min IS NULL OR rate_max IS NULL OR rate_min <= rate_max)
);
CREATE UNIQUE INDEX uq_creators_user_id ON creators (user_id);
CREATE UNIQUE INDEX uq_creators_username_lower ON creators (lower(username));
CREATE INDEX idx_creators_role_country_tier ON creators (primary_role, country, budget_tier);
CREATE INDEX idx_creators_verification_status ON creators (verification_status);

CREATE TABLE creator_secondary_roles (
    creator_id UUID        NOT NULL REFERENCES creators (id),
    role       VARCHAR(20) NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    PRIMARY KEY (creator_id, role)
);

CREATE TABLE creator_portfolio_items (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id  UUID         NOT NULL REFERENCES creators (id),
    media_url   VARCHAR(600) NOT NULL,
    storage_key VARCHAR(500) NOT NULL, -- ajout : clé de l'objet dans le stockage S3
    media_type  VARCHAR(20)  NOT NULL CHECK (media_type IN ('IMAGE', 'VIDEO', 'AUDIO', 'DOCUMENT')),
    title       VARCHAR(200),
    description TEXT,
    position    INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_creator_portfolio_items_creator_id ON creator_portfolio_items (creator_id);

CREATE TABLE creator_availability (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id UUID        NOT NULL REFERENCES creators (id),
    start_date DATE        NOT NULL,
    end_date   DATE        NOT NULL,
    kind       VARCHAR(20) NOT NULL CHECK (kind IN ('AVAILABLE', 'BLOCKED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT chk_creator_availability_dates CHECK (start_date <= end_date)
);
CREATE INDEX idx_creator_availability_creator_start ON creator_availability (creator_id, start_date);

-- Compte Stripe Connect du créateur (alimenté en phase 5).
CREATE TABLE creator_payout_accounts (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id        UUID        NOT NULL REFERENCES creators (id),
    stripe_account_id VARCHAR(100),
    onboarding_status VARCHAR(20) NOT NULL DEFAULT 'NOT_STARTED' CHECK (onboarding_status IN
        ('NOT_STARTED', 'PENDING', 'COMPLETE', 'RESTRICTED')),
    charges_enabled   BOOLEAN     NOT NULL DEFAULT FALSE,
    payouts_enabled   BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_creator_payout_accounts_creator_id ON creator_payout_accounts (creator_id);
