-- V6 : Groupe C (partie matching) — équipes suggérées et propositions de campagne.
-- Ajouts par rapport à la liste de la spec : suggested_teams.currency ; campaign_proposals.name, budget_tier, currency.

CREATE TABLE suggested_teams (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brief_id      UUID           NOT NULL REFERENCES briefs (id),
    name          VARCHAR(200)   NOT NULL,
    description   TEXT,
    total_cost    NUMERIC(12, 2) NOT NULL CHECK (total_cost >= 0),
    currency      CHAR(3)        NOT NULL DEFAULT 'EUR',
    budget_tier   VARCHAR(20) CHECK (budget_tier IN ('BUDGET_FRIENDLY', 'STANDARD', 'PREMIUM')),
    moodboard_url VARCHAR(600),
    score         NUMERIC(5, 4) CHECK (score IS NULL OR (score >= 0 AND score <= 1)),
    status        VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED')),
    generated_by  VARCHAR(20)    NOT NULL CHECK (generated_by IN ('RULES', 'AI', 'ADMIN')),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at    TIMESTAMPTZ
);
CREATE INDEX idx_suggested_teams_brief_id ON suggested_teams (brief_id);

CREATE TABLE suggested_team_members (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    suggested_team_id  UUID           NOT NULL REFERENCES suggested_teams (id),
    creator_id         UUID           NOT NULL REFERENCES creators (id),
    role               VARCHAR(20)    NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    rate               NUMERIC(12, 2) NOT NULL CHECK (rate >= 0),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ,
    CONSTRAINT uq_suggested_team_members UNIQUE (suggested_team_id, creator_id, role)
);
CREATE INDEX idx_suggested_team_members_creator_id ON suggested_team_members (creator_id);

CREATE TABLE campaign_proposals (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brief_id                 UUID           NOT NULL REFERENCES briefs (id),
    campaign_size_id         UUID           NOT NULL REFERENCES campaign_sizes (id),
    name                     VARCHAR(200)   NOT NULL,
    budget_tier              VARCHAR(20) CHECK (budget_tier IN ('BUDGET_FRIENDLY', 'STANDARD', 'PREMIUM')),
    moodboard_url            VARCHAR(600),
    total_cost               NUMERIC(12, 2) NOT NULL CHECK (total_cost >= 0),
    currency                 CHAR(3)        NOT NULL DEFAULT 'EUR',
    deliverables_description TEXT,
    status                   VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED')),
    created_at               TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at               TIMESTAMPTZ
);
CREATE INDEX idx_campaign_proposals_brief_id ON campaign_proposals (brief_id);
