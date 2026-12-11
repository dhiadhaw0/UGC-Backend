-- Passerelle de paiement : chaque paiement et chaque compte de versement retient la passerelle qui l'a créé, pour que
-- l'annulation, le remboursement et les virements repartent par elle (E2). Les lignes existantes sont toutes Stripe.
ALTER TABLE payments
    ADD COLUMN provider VARCHAR(20) NOT NULL DEFAULT 'STRIPE',
    ADD CONSTRAINT payments_provider_check CHECK (provider IN ('STRIPE'));

ALTER TABLE creator_payout_accounts
    ADD COLUMN provider VARCHAR(20) NOT NULL DEFAULT 'STRIPE',
    ADD CONSTRAINT creator_payout_accounts_provider_check CHECK (provider IN ('STRIPE'));
