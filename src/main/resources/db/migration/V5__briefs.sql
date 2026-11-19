-- V5 : Groupe C (partie brief) — Smart Brief en 5 questions : objectif, style, lieu, timeline, budget.
-- Les champs sont nullables : un brouillon se remplit étape par étape ; la complétude est vérifiée à la soumission.

CREATE TABLE briefs (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id           UUID        NOT NULL REFERENCES brands (id),
    production_type_id UUID REFERENCES production_types (id),
    objective          TEXT,
    style              TEXT,
    location           VARCHAR(200),
    timeline_start     DATE,
    timeline_end       DATE,
    budget_tier        VARCHAR(20) CHECK (budget_tier IN ('BUDGET_FRIENDLY', 'STANDARD', 'PREMIUM')),
    budget_amount      NUMERIC(12, 2) CHECK (budget_amount IS NULL OR budget_amount > 0),
    currency           CHAR(3)     NOT NULL DEFAULT 'EUR',
    campaign_size      VARCHAR(1) CHECK (campaign_size IN ('S', 'M', 'L')),
    booking_mode       VARCHAR(20) CHECK (booking_mode IN ('BUILD', 'SUGGEST', 'CURATED')),
    status             VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN
        ('DRAFT', 'SUBMITTED', 'MATCHED', 'BOOKED', 'CANCELLED')),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ,
    CONSTRAINT chk_briefs_timeline CHECK (timeline_start IS NULL OR timeline_end IS NULL OR timeline_start <= timeline_end)
);
CREATE INDEX idx_briefs_brand_status ON briefs (brand_id, status);
CREATE INDEX idx_briefs_production_type_id ON briefs (production_type_id);
