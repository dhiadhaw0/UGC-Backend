-- F-4 : codes promo et parrainage de marques.
--
-- Principe : un SEUL levier, la commission de la plateforme, financé par la plateforme. Aucun mouvement d'argent nouveau
-- (ni crédit, ni portefeuille, ni remise sur le montant payé) : le séquestre, le grand livre, les virements et les factures
-- ne changent pas. Un avantage = un taux de commission réduit pendant une période, COPIÉ à l'octroi (modifier ou désactiver
-- un code ne change jamais un avantage déjà accordé). Le taux d'un paiement est lu une fois, à sa création
-- (CommissionService.percentFor) puis gelé sur lui (payments.fee_percent) : un avantage n'agit jamais sur un paiement existant.
-- Pas de cumul : le taux appliqué est le plus bas parmi la base (standard ou formule d'abonnement) et les avantages actifs.
-- Parrainage entre MARQUES seulement (la récompense est une remise de commission, qu'un créateur ne paie pas).

CREATE TABLE promo_codes (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code               VARCHAR(40)   NOT NULL,
    name               VARCHAR(120)  NOT NULL,
    commission_percent NUMERIC(5, 2) NOT NULL CHECK (commission_percent >= 0 AND commission_percent <= 100),
    duration_days      INT           NOT NULL CHECK (duration_days >= 1 AND duration_days <= 365),
    valid_from         TIMESTAMPTZ,
    valid_until        TIMESTAMPTZ,
    max_redemptions    INT CHECK (max_redemptions IS NULL OR max_redemptions >= 1),
    active             BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT chk_promo_codes_window CHECK (valid_from IS NULL OR valid_until IS NULL OR valid_until > valid_from)
);
CREATE UNIQUE INDEX uq_promo_codes_code ON promo_codes (upper(code));

CREATE TABLE referrals (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    referrer_brand_id UUID        NOT NULL REFERENCES brands (id),
    referred_brand_id UUID        NOT NULL REFERENCES brands (id),
    status            VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'REWARDED')),
    rewarded_at       TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_referrals_not_self CHECK (referrer_brand_id <> referred_brand_id)
);
-- un filleul n'a qu'un parrain
CREATE UNIQUE INDEX uq_referrals_referred ON referrals (referred_brand_id);
CREATE INDEX idx_referrals_referrer ON referrals (referrer_brand_id);

CREATE TABLE commission_grants (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id           UUID          NOT NULL REFERENCES brands (id),
    source             VARCHAR(10)   NOT NULL CHECK (source IN ('PROMO', 'REFERRAL')),
    promo_code_id      UUID REFERENCES promo_codes (id),
    referral_id        UUID REFERENCES referrals (id),
    commission_percent NUMERIC(5, 2) NOT NULL CHECK (commission_percent >= 0 AND commission_percent <= 100),
    starts_at          TIMESTAMPTZ   NOT NULL,
    ends_at            TIMESTAMPTZ   NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT chk_commission_grants_period CHECK (ends_at > starts_at),
    CONSTRAINT chk_commission_grants_origin CHECK (
        (source = 'PROMO' AND promo_code_id IS NOT NULL AND referral_id IS NULL)
        OR (source = 'REFERRAL' AND referral_id IS NOT NULL AND promo_code_id IS NULL))
);
CREATE INDEX idx_commission_grants_brand ON commission_grants (brand_id, ends_at DESC);
-- un code ne sert qu'une fois par marque
CREATE UNIQUE INDEX uq_commission_grants_promo ON commission_grants (promo_code_id, brand_id) WHERE promo_code_id IS NOT NULL;
-- une récompense par marque et par parrainage (parrain et filleul reçoivent chacun la leur)
CREATE UNIQUE INDEX uq_commission_grants_referral ON commission_grants (referral_id, brand_id) WHERE referral_id IS NOT NULL;

ALTER TABLE brands ADD COLUMN referral_code VARCHAR(12);
CREATE UNIQUE INDEX uq_brands_referral_code ON brands (referral_code) WHERE referral_code IS NOT NULL;

-- Désactivé par défaut : 0 jour = pas de récompense de parrainage. Aucun montant n'est imposé.
INSERT INTO platform_settings (key, value, description) VALUES
    ('referral_reward_days',    '0', 'Durée (jours) de la remise de commission offerte au parrain et au filleul à la première réservation payée du filleul (0 = parrainage sans récompense)'),
    ('referral_reward_percent', '0', 'Commission (%) appliquée pendant la récompense de parrainage');
