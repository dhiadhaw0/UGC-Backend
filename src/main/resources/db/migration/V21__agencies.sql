-- Mode agence : un créateur (le propriétaire) forme une agence avec d'autres créateurs. L'agence se réserve par son
-- propriétaire ; à la libération d'une part, le versement est réparti entre les membres selon des pourcentages FIGÉS
-- au moment de la réservation (booking_member_payout_shares). Chaque membre est payé seul, sur son propre compte de
-- paiement, et la commission de la plateforme est calculée sur la part de chacun. Aucun portefeuille interne.

CREATE TABLE agencies (
    id                         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_creator_id           UUID         NOT NULL REFERENCES creators (id),
    name                       VARCHAR(120) NOT NULL,
    description                TEXT,
    account_manager_creator_id UUID REFERENCES creators (id),
    created_at                 TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                 TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at                 TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_agencies_owner ON agencies (owner_creator_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_agencies_account_manager ON agencies (account_manager_creator_id);

CREATE TABLE agency_members (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agency_id   UUID        NOT NULL REFERENCES agencies (id),
    creator_id  UUID        NOT NULL REFERENCES creators (id),
    status      VARCHAR(20) NOT NULL CHECK (status IN ('INVITED', 'ACTIVE', 'DECLINED', 'LEFT', 'REMOVED')),
    -- part des revenus de l'agence, en points de base (10000 = 100 %) ; la somme des membres ACTIVE vaut toujours 10000
    share_bps   INTEGER     NOT NULL DEFAULT 0 CHECK (share_bps BETWEEN 0 AND 10000),
    joined_at   TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_agency_members_agency ON agency_members (agency_id);
CREATE INDEX idx_agency_members_creator ON agency_members (creator_id);
-- un créateur appartient à une seule agence à la fois, et n'est invité qu'une fois par agence
CREATE UNIQUE INDEX uq_agency_members_active_creator ON agency_members (creator_id) WHERE status = 'ACTIVE';
CREATE UNIQUE INDEX uq_agency_members_open ON agency_members (agency_id, creator_id) WHERE status IN ('INVITED', 'ACTIVE');

-- Pourcentages figés à la création du membre de réservation (immuables, jamais modifiés ensuite).
CREATE TABLE booking_member_payout_shares (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_member_id UUID        NOT NULL REFERENCES booking_members (id),
    creator_id        UUID        NOT NULL REFERENCES creators (id),
    share_bps         INTEGER     NOT NULL CHECK (share_bps BETWEEN 1 AND 10000),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_payout_shares_member_creator ON booking_member_payout_shares (booking_member_id, creator_id);
CREATE INDEX idx_payout_shares_creator ON booking_member_payout_shares (creator_id);

-- Ce que chaque membre a reçu quand une part partagée est libérée.
CREATE TABLE split_payouts (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_split_id   UUID           NOT NULL REFERENCES payment_splits (id),
    creator_id         UUID           NOT NULL REFERENCES creators (id),
    gross              NUMERIC(12, 2) NOT NULL CHECK (gross > 0),
    platform_fee       NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (platform_fee >= 0),
    stripe_transfer_id VARCHAR(100),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_split_payouts_split_creator ON split_payouts (payment_split_id, creator_id);
CREATE INDEX idx_split_payouts_creator ON split_payouts (creator_id);
