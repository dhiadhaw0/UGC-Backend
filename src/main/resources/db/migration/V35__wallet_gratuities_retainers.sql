-- E3 : portefeuille du créateur et retraits, pourboires / bonus, engagements mensuels.
--
-- 1. Mode de versement au choix du créateur : STRIPE (transfert automatique à la libération, comme avant) ou WALLET (la part
--    nette est créditée à un solde interne ; le créateur demande ensuite un retrait par virement bancaire, que l'admin
--    exécute à la main puis marque « payé » avec une référence, ou refuse : le solde est alors rendu).
-- 2. Pourboires / bonus : un paiement distinct (passerelle habituelle), libéré aussitôt au créateur, sans séquestre, pour
--    une réservation terminée.
-- 3. Engagement mensuel : un forfait convenu ; chaque mois l'application crée une réservation et prévient la marque de la
--    payer (séquestre habituel). Aucun prélèvement automatique, aucune carte enregistrée.
--
-- Le solde interne est un registre append-only (déclencheur) : un solde se lit en additionnant les écritures, jamais en
-- éditant une colonne.

ALTER TABLE creators
    ADD COLUMN payout_mode VARCHAR(10) NOT NULL DEFAULT 'STRIPE' CHECK (payout_mode IN ('STRIPE', 'WALLET'));

-- ---------------------------------------------------------------- compte bancaire (RIB / IBAN chiffré)
CREATE TABLE wallet_bank_accounts (
    creator_id        UUID PRIMARY KEY REFERENCES creators (id),
    holder_name       VARCHAR(120) NOT NULL,
    bank_name         VARCHAR(120),
    account_encrypted TEXT         NOT NULL,
    account_last4     VARCHAR(4)   NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------- demandes de retrait
CREATE TABLE withdrawal_requests (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id        UUID           NOT NULL REFERENCES creators (id),
    amount            NUMERIC(12, 3) NOT NULL CHECK (amount > 0),
    currency          CHAR(3)        NOT NULL,
    status            VARCHAR(12)    NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'PAID', 'REJECTED', 'CANCELLED')),
    -- copie du compte au moment de la demande : changer de RIB ne réécrit jamais une demande en cours
    holder_name       VARCHAR(120)   NOT NULL,
    bank_name         VARCHAR(120),
    account_encrypted TEXT           NOT NULL,
    account_last4     VARCHAR(4)     NOT NULL,
    reference         VARCHAR(100),
    admin_note        VARCHAR(500),
    decided_by        UUID REFERENCES users (id),
    decided_at        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_withdrawal_paid_has_reference CHECK (status <> 'PAID' OR reference IS NOT NULL)
);
-- une seule demande ouverte à la fois par créateur
CREATE UNIQUE INDEX uq_withdrawal_one_open ON withdrawal_requests (creator_id) WHERE status = 'REQUESTED';
CREATE INDEX idx_withdrawal_creator ON withdrawal_requests (creator_id, created_at DESC);
CREATE INDEX idx_withdrawal_status ON withdrawal_requests (status, created_at);
CREATE INDEX idx_withdrawal_decided_by ON withdrawal_requests (decided_by);

-- ---------------------------------------------------------------- registre du solde
CREATE TABLE wallet_entries (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id    UUID           NOT NULL REFERENCES creators (id),
    kind          VARCHAR(20)    NOT NULL CHECK (kind IN ('CREDIT_RELEASE', 'WITHDRAWAL_HOLD', 'WITHDRAWAL_RETURN')),
    amount        NUMERIC(12, 3) NOT NULL,
    currency      CHAR(3)        NOT NULL,
    split_id      UUID REFERENCES payment_splits (id),
    withdrawal_id UUID REFERENCES withdrawal_requests (id),
    description   VARCHAR(200),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_wallet_entry_shape CHECK (
        (kind = 'CREDIT_RELEASE' AND amount > 0 AND split_id IS NOT NULL AND withdrawal_id IS NULL)
        OR (kind = 'WITHDRAWAL_HOLD' AND amount < 0 AND split_id IS NULL AND withdrawal_id IS NOT NULL)
        OR (kind = 'WITHDRAWAL_RETURN' AND amount > 0 AND split_id IS NULL AND withdrawal_id IS NOT NULL))
);
-- rejouer une libération ne crédite jamais deux fois ; une demande est retenue une fois et rendue au plus une fois
CREATE UNIQUE INDEX uq_wallet_credit_per_split ON wallet_entries (split_id, creator_id) WHERE kind = 'CREDIT_RELEASE';
CREATE UNIQUE INDEX uq_wallet_hold_per_withdrawal ON wallet_entries (withdrawal_id) WHERE kind = 'WITHDRAWAL_HOLD';
CREATE UNIQUE INDEX uq_wallet_return_per_withdrawal ON wallet_entries (withdrawal_id) WHERE kind = 'WITHDRAWAL_RETURN';
CREATE INDEX idx_wallet_entries_creator ON wallet_entries (creator_id, created_at DESC);
CREATE INDEX idx_wallet_entries_split ON wallet_entries (split_id);
CREATE INDEX idx_wallet_entries_withdrawal ON wallet_entries (withdrawal_id);

CREATE FUNCTION forbid_wallet_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'wallet_entries is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_wallet_entries_append_only
    BEFORE UPDATE OR DELETE ON wallet_entries
    FOR EACH ROW EXECUTE FUNCTION forbid_wallet_mutation();
CREATE TRIGGER trg_wallet_entries_no_truncate
    BEFORE TRUNCATE ON wallet_entries
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_wallet_mutation();

-- ---------------------------------------------------------------- pourboires et bonus
CREATE TABLE gratuities (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id UUID           NOT NULL REFERENCES bookings (id),
    brand_id   UUID           NOT NULL REFERENCES brands (id),
    creator_id UUID           NOT NULL REFERENCES creators (id),
    kind       VARCHAR(10)    NOT NULL CHECK (kind IN ('TIP', 'BONUS')),
    amount     NUMERIC(12, 3) NOT NULL CHECK (amount > 0),
    currency   CHAR(3)        NOT NULL,
    message    VARCHAR(300),
    status     VARCHAR(10)    NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PAID', 'FAILED')),
    paid_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_gratuities_booking ON gratuities (booking_id, created_at DESC);
CREATE INDEX idx_gratuities_brand ON gratuities (brand_id);
CREATE INDEX idx_gratuities_creator ON gratuities (creator_id, created_at DESC);

-- un paiement vise une réservation, une campagne OU un pourboire/bonus
ALTER TABLE payments ADD COLUMN gratuity_id UUID REFERENCES gratuities (id);
ALTER TABLE payments DROP CONSTRAINT chk_payments_one_target;
ALTER TABLE payments ADD CONSTRAINT chk_payments_one_target CHECK (
    (CASE WHEN booking_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN ugc_campaign_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN gratuity_id IS NULL THEN 0 ELSE 1 END) = 1);
CREATE UNIQUE INDEX uq_payments_gratuity ON payments (gratuity_id) WHERE gratuity_id IS NOT NULL AND status <> 'FAILED';
CREATE INDEX idx_payments_gratuity ON payments (gratuity_id);

-- la part d'un pourboire : ni membre de réservation (une part par membre existe déjà pour la réservation), ni créateur de
-- campagne. `share_member_id` garde le membre de la réservation pour retrouver les parts figées d'une agence.
ALTER TABLE payment_splits ADD COLUMN gratuity_id     UUID REFERENCES gratuities (id);
ALTER TABLE payment_splits ADD COLUMN share_member_id UUID REFERENCES booking_members (id);
ALTER TABLE payment_splits DROP CONSTRAINT chk_payment_splits_one_target;
ALTER TABLE payment_splits ADD CONSTRAINT chk_payment_splits_one_target CHECK (
    (CASE WHEN booking_member_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN campaign_creator_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN gratuity_id IS NULL THEN 0 ELSE 1 END) = 1);
ALTER TABLE payment_splits ADD CONSTRAINT chk_payment_splits_gratuity_member
    CHECK ((gratuity_id IS NULL) = (share_member_id IS NULL));
CREATE UNIQUE INDEX uq_payment_splits_gratuity ON payment_splits (gratuity_id) WHERE gratuity_id IS NOT NULL;
CREATE INDEX idx_payment_splits_share_member ON payment_splits (share_member_id);

-- ---------------------------------------------------------------- engagements mensuels
CREATE TABLE retainers (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id       UUID           NOT NULL REFERENCES brands (id),
    creator_id     UUID           NOT NULL REFERENCES creators (id),
    title          VARCHAR(160)   NOT NULL,
    description    VARCHAR(2000),
    monthly_amount NUMERIC(12, 3) NOT NULL CHECK (monthly_amount > 0),
    currency       CHAR(3)        NOT NULL,
    delivery_days  INT CHECK (delivery_days IS NULL OR delivery_days BETWEEN 1 AND 365),
    start_date     DATE           NOT NULL,
    end_date       DATE,
    status         VARCHAR(10)    NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED', 'ACTIVE', 'DECLINED', 'ENDED')),
    -- jour (1er du mois courant du cycle) où la prochaine réservation doit être créée ; NULL tant que non actif
    next_cycle_on  DATE,
    ended_reason   VARCHAR(300),
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_retainer_dates CHECK (end_date IS NULL OR end_date >= start_date)
);
CREATE INDEX idx_retainers_brand ON retainers (brand_id, created_at DESC);
CREATE INDEX idx_retainers_creator ON retainers (creator_id, created_at DESC);
CREATE INDEX idx_retainers_due ON retainers (next_cycle_on) WHERE status = 'ACTIVE';

CREATE TABLE retainer_cycles (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    retainer_id  UUID        NOT NULL REFERENCES retainers (id),
    period_month DATE        NOT NULL,
    booking_id   UUID        NOT NULL REFERENCES bookings (id),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_retainer_cycle_month UNIQUE (retainer_id, period_month)
);
CREATE INDEX idx_retainer_cycles_booking ON retainer_cycles (booking_id);

ALTER TABLE bookings DROP CONSTRAINT bookings_source_type_check;
ALTER TABLE bookings ADD CONSTRAINT bookings_source_type_check
    CHECK (source_type IN ('BRIEF', 'JOB', 'GIG', 'QUOTE', 'RETAINER'));

INSERT INTO platform_settings (key, value, description) VALUES
    ('wallet_min_withdrawal',       '0', 'Montant minimum d''une demande de retrait du portefeuille (0 = aucun minimum)'),
    ('gratuity_commission_percent', '0', 'Commission (%) prélevée sur un pourboire ou un bonus (0 par défaut)');
