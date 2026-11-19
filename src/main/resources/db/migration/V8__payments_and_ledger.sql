-- V8 : Groupe F — Paiement et escrow (spec sections 5 et 10).
-- Règles : montants NUMERIC(12,2), verrouillage optimiste (version) sur payments et payment_splits,
-- grand livre append-only (un trigger interdit UPDATE et DELETE), webhooks Stripe idempotents (stripe_events).
-- Ajouts par rapport à la spec : payment_splits.platform_fee ; refunds.requested_by / currency ; ledger_entries.currency / memo.

CREATE TABLE payments (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id               UUID           NOT NULL REFERENCES bookings (id),
    brand_id                 UUID           NOT NULL REFERENCES brands (id),
    amount                   NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    platform_fee             NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (platform_fee >= 0),
    currency                 CHAR(3)        NOT NULL DEFAULT 'EUR',
    status                   VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN
        ('PENDING', 'ESCROWED', 'PARTIALLY_RELEASED', 'RELEASED', 'REFUNDED', 'FAILED')),
    stripe_payment_intent_id VARCHAR(100),
    paid_at                  TIMESTAMPTZ,
    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at               TIMESTAMPTZ
);
-- un seul paiement actif par booking ; un paiement FAILED (PaymentIntent annulé) peut être refait
CREATE UNIQUE INDEX uq_payments_booking_id ON payments (booking_id) WHERE status <> 'FAILED';
CREATE UNIQUE INDEX uq_payments_stripe_payment_intent_id ON payments (stripe_payment_intent_id)
    WHERE stripe_payment_intent_id IS NOT NULL;
CREATE INDEX idx_payments_brand_status ON payments (brand_id, status);

CREATE TABLE payment_splits (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id         UUID           NOT NULL REFERENCES payments (id),
    creator_id         UUID           NOT NULL REFERENCES creators (id),
    booking_member_id  UUID           NOT NULL REFERENCES booking_members (id),
    amount             NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    platform_fee       NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (platform_fee >= 0),
    status             VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'RELEASED', 'REFUNDED')),
    stripe_transfer_id VARCHAR(100),
    released_at        TIMESTAMPTZ,
    version            BIGINT         NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ
);
CREATE INDEX idx_payment_splits_payment_id ON payment_splits (payment_id);
CREATE UNIQUE INDEX uq_payment_splits_member ON payment_splits (booking_member_id);

CREATE TABLE refunds (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id       UUID           NOT NULL REFERENCES payments (id),
    amount           NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    currency         CHAR(3)        NOT NULL DEFAULT 'EUR',
    reason           VARCHAR(500),
    stripe_refund_id VARCHAR(100),
    status           VARCHAR(20)    NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    requested_by     UUID,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at       TIMESTAMPTZ
);
CREATE INDEX idx_refunds_payment_id ON refunds (payment_id);

-- Grand livre en partie double : pour chaque paiement, somme des DEBIT = somme des CREDIT.
CREATE TABLE ledger_entries (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id UUID           NOT NULL REFERENCES payments (id),
    account    VARCHAR(20)    NOT NULL CHECK (account IN ('BRAND', 'ESCROW', 'CREATOR', 'PLATFORM')),
    direction  VARCHAR(10)    NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount     NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    currency   CHAR(3)        NOT NULL DEFAULT 'EUR',
    memo       VARCHAR(200),
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_entries_payment_id ON ledger_entries (payment_id, created_at);

-- Append-only : aucune écriture ne peut être modifiée ni supprimée (corriger = écrire une écriture inverse).
CREATE FUNCTION forbid_ledger_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only (% is forbidden)', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_append_only
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();
CREATE TRIGGER trg_ledger_entries_no_truncate
    BEFORE TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_ledger_mutation();

-- Idempotence des webhooks Stripe : un événement n'est traité qu'une fois.
CREATE TABLE stripe_events (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    stripe_event_id VARCHAR(100) NOT NULL,
    type            VARCHAR(100) NOT NULL,
    payload         JSONB        NOT NULL,
    processed_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_stripe_events_stripe_event_id ON stripe_events (stripe_event_id);

-- Compte Stripe Connect : le flag payouts_enabled conditionne l'invitation d'un créateur (spec section 10).
ALTER TABLE creator_payout_accounts ADD COLUMN details_submitted BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO platform_settings (key, value, description) VALUES
    ('require_payout_account', 'true',
     'Un créateur sans compte Stripe Connect payouts_enabled ne peut pas être proposé ni invité (true/false)');
