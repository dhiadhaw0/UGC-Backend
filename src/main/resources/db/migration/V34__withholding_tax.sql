-- Retenue à la source (E1 bis). Désactivée par défaut (`withholding_enabled` = false). Quand elle est active, à la
-- libération d'une part la plateforme retient `withholding_percent` % (base : net après commission, ou brut) sur ce
-- qu'elle verse au créateur, le pose sur un compte du grand livre TAX (à reverser à l'administration fiscale, hors
-- plateforme) et remet au créateur un CERTIFICAT DE RETENUE. Un créateur peut être exonéré par l'admin.
-- Taux, base et cas d'exonération sont des paramètres à FAIRE VALIDER par un comptable avant toute activation.

ALTER TABLE payment_splits
    ADD COLUMN withholding_amount  NUMERIC(12, 3) NOT NULL DEFAULT 0 CHECK (withholding_amount >= 0),
    ADD COLUMN withholding_percent NUMERIC(5, 2)  NOT NULL DEFAULT 0 CHECK (withholding_percent >= 0 AND withholding_percent <= 100);

ALTER TABLE split_payouts
    ADD COLUMN withholding_amount NUMERIC(12, 3) NOT NULL DEFAULT 0 CHECK (withholding_amount >= 0);

ALTER TABLE creators
    ADD COLUMN withholding_exempt BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE ledger_entries DROP CONSTRAINT ledger_entries_account_check;
ALTER TABLE ledger_entries ADD CONSTRAINT ledger_entries_account_check
    CHECK (account IN ('BRAND', 'ESCROW', 'CREATOR', 'PLATFORM', 'TAX'));

-- Un 3e type de document : le certificat de retenue (CR-AAAA-000001).
ALTER TABLE invoice_sequences DROP CONSTRAINT invoice_sequences_kind_check;
ALTER TABLE invoice_sequences ALTER COLUMN kind TYPE VARCHAR(30);
ALTER TABLE invoice_sequences ADD CONSTRAINT invoice_sequences_kind_check
    CHECK (kind IN ('COMMISSION_INVOICE', 'PAYOUT_STATEMENT', 'WITHHOLDING_CERTIFICATE'));

ALTER TABLE invoices DROP CONSTRAINT invoices_kind_check;
ALTER TABLE invoices ALTER COLUMN kind TYPE VARCHAR(30);
ALTER TABLE invoices ADD CONSTRAINT invoices_kind_check
    CHECK (kind IN ('COMMISSION_INVOICE', 'PAYOUT_STATEMENT', 'WITHHOLDING_CERTIFICATE'));
ALTER TABLE invoices
    ADD COLUMN withholding_percent NUMERIC(5, 2)  NOT NULL DEFAULT 0 CHECK (withholding_percent >= 0 AND withholding_percent <= 100),
    ADD COLUMN withholding_amount  NUMERIC(12, 3) NOT NULL DEFAULT 0 CHECK (withholding_amount >= 0);

INSERT INTO platform_settings (key, value, description) VALUES
    ('withholding_enabled', 'false', 'Retenir la retenue à la source sur les versements aux créateurs (exige la facturation active et un taux > 0)'),
    ('withholding_percent', '0',     'Taux (%) de la retenue à la source (à valider par un comptable)'),
    ('withholding_base',    'NET',   'Base de la retenue : NET (part moins commission) ou GROSS (part brute)');
