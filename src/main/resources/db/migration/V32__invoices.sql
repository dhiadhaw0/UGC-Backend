-- Facturation (phase E1). La commission de la plateforme est retenue sur la part de chaque créateur à la libération
-- du séquestre : la plateforme facture donc SA COMMISSION AU CRÉATEUR (le montant retenu est traité comme TTC : la TVA
-- en est extraite, aucun flux d'argent ne change), et remet au créateur un RELEVÉ de ce qu'il a reçu (document non fiscal).
-- Les documents sont IMMUABLES (un déclencheur refuse toute modification ou suppression) et numérotés sans trou
-- (FA-AAAA-000001 pour les factures, RV-AAAA-000001 pour les relevés). Les taux et l'identité de l'émetteur sont des
-- paramètres ; rien n'est émis tant que `invoicing_enabled` n'est pas à `true`. Valeurs à faire valider par un comptable.

CREATE TABLE billing_profiles (
    user_id     UUID PRIMARY KEY REFERENCES users (id),
    legal_name  VARCHAR(200) NOT NULL,
    tax_id      VARCHAR(40),
    address     VARCHAR(400) NOT NULL,
    country     CHAR(2)      NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE invoice_sequences (
    kind        VARCHAR(20) NOT NULL CHECK (kind IN ('COMMISSION_INVOICE', 'PAYOUT_STATEMENT')),
    year        INTEGER     NOT NULL,
    last_number INTEGER     NOT NULL CHECK (last_number >= 0),
    PRIMARY KEY (kind, year)
);

CREATE TABLE invoices (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    number            VARCHAR(20)    NOT NULL UNIQUE,
    kind              VARCHAR(20)    NOT NULL CHECK (kind IN ('COMMISSION_INVOICE', 'PAYOUT_STATEMENT')),
    recipient_user_id UUID           NOT NULL REFERENCES users (id),
    creator_id        UUID           NOT NULL REFERENCES creators (id),
    payment_id        UUID           NOT NULL REFERENCES payments (id),
    split_id          UUID           NOT NULL REFERENCES payment_splits (id),
    booking_id        UUID REFERENCES bookings (id),
    ugc_campaign_id   UUID REFERENCES ugc_campaigns (id),
    currency          CHAR(3)        NOT NULL,
    gross             NUMERIC(12, 3) NOT NULL CHECK (gross >= 0),
    commission_ttc    NUMERIC(12, 3) NOT NULL CHECK (commission_ttc >= 0),
    commission_ht     NUMERIC(12, 3) NOT NULL CHECK (commission_ht >= 0),
    vat_percent       NUMERIC(5, 2)  NOT NULL CHECK (vat_percent >= 0 AND vat_percent <= 100),
    vat_amount        NUMERIC(12, 3) NOT NULL CHECK (vat_amount >= 0),
    net_paid          NUMERIC(12, 3) NOT NULL CHECK (net_paid >= 0),
    description       VARCHAR(300)   NOT NULL,
    issuer_name       VARCHAR(200)   NOT NULL,
    issuer_tax_id     VARCHAR(40)    NOT NULL,
    issuer_address    VARCHAR(400)   NOT NULL,
    recipient_name    VARCHAR(200)   NOT NULL,
    recipient_tax_id  VARCHAR(40),
    recipient_address VARCHAR(400),
    issued_at         TIMESTAMPTZ    NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uq_invoice_per_payee UNIQUE (split_id, creator_id, kind),
    CONSTRAINT ck_invoice_one_source CHECK ((booking_id IS NULL) <> (ugc_campaign_id IS NULL))
);
CREATE INDEX idx_invoices_recipient ON invoices (recipient_user_id, issued_at DESC);
CREATE INDEX idx_invoices_creator ON invoices (creator_id);
CREATE INDEX idx_invoices_payment ON invoices (payment_id);
CREATE INDEX idx_invoices_booking ON invoices (booking_id);
CREATE INDEX idx_invoices_campaign ON invoices (ugc_campaign_id);

-- Un document émis ne se modifie ni ne se supprime jamais (une correction = un nouveau document).
CREATE FUNCTION invoices_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'invoices are immutable';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_invoices_immutable BEFORE UPDATE OR DELETE ON invoices
    FOR EACH ROW EXECUTE FUNCTION invoices_immutable();

INSERT INTO platform_settings (key, value, description) VALUES
    ('invoicing_enabled',      'false', 'Émettre factures de commission et relevés à chaque libération (exige l''identité de l''émetteur)'),
    ('invoice_vat_percent',    '19',    'TVA (%) incluse dans la commission retenue ; 0 si la plateforme n''est pas assujettie (à valider par un comptable)'),
    ('invoice_issuer_name',    '',      'Raison sociale de l''émetteur des factures'),
    ('invoice_issuer_tax_id',  '',      'Matricule fiscal de l''émetteur'),
    ('invoice_issuer_address', '',      'Adresse de l''émetteur');
