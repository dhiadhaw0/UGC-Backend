-- E4 : formules d'abonnement des marques et commission variable.
--
-- 1. Formules (catalogue géré par l'admin) : un prix mensuel et le taux de commission appliqué aux paiements de la marque
--    abonnée. Sans abonnement actif, le taux est celui du réglage `platform_fee_percent`.
-- 2. Abonnements : une ligne par période payée (un mois). Prix et taux sont COPIÉS à la souscription : modifier ou
--    désactiver une formule ne change jamais une période déjà payée. Pas de prélèvement automatique, pas de carte
--    enregistrée : la marque paie chaque période à la main ; sans renouvellement, la formule s'arrête à la fin de la période.
-- 3. Le taux de commission est GELÉ sur chaque paiement (`payments.fee_percent`) à sa création : changer de formule
--    entre le paiement et la libération ne change pas la commission de ce paiement. NULL = paiement antérieur, qui
--    continue d'utiliser le réglage courant.
-- 4. Un abonnement se paie par la passerelle habituelle ; l'argent va directement à la plateforme (pas de séquestre).

CREATE TABLE subscription_plans (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code               VARCHAR(40)    NOT NULL UNIQUE,
    name               VARCHAR(80)    NOT NULL,
    description        VARCHAR(500),
    monthly_price      NUMERIC(12, 3) NOT NULL CHECK (monthly_price > 0),
    currency           CHAR(3)        NOT NULL,
    commission_percent NUMERIC(5, 2)  NOT NULL CHECK (commission_percent >= 0 AND commission_percent <= 100),
    active             BOOLEAN        NOT NULL DEFAULT TRUE,
    sort_order         INT            NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE brand_subscriptions (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id             UUID           NOT NULL REFERENCES brands (id),
    plan_id              UUID           NOT NULL REFERENCES subscription_plans (id),
    status               VARCHAR(10)    NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACTIVE', 'FAILED', 'EXPIRED')),
    price                NUMERIC(12, 3) NOT NULL CHECK (price > 0),
    currency             CHAR(3)        NOT NULL,
    commission_percent   NUMERIC(5, 2)  NOT NULL CHECK (commission_percent >= 0 AND commission_percent <= 100),
    period_start         TIMESTAMPTZ,
    period_end           TIMESTAMPTZ,
    paid_at              TIMESTAMPTZ,
    expiring_notified_at TIMESTAMPTZ,
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT chk_brand_subscriptions_period CHECK (status NOT IN ('ACTIVE', 'EXPIRED') OR (period_start IS NOT NULL AND period_end > period_start))
);
CREATE INDEX idx_brand_subscriptions_brand ON brand_subscriptions (brand_id, period_end DESC);
CREATE INDEX idx_brand_subscriptions_plan ON brand_subscriptions (plan_id);
-- Une seule période en attente de paiement par marque : un double appui ne crée pas deux paiements.
CREATE UNIQUE INDEX uq_brand_subscriptions_pending ON brand_subscriptions (brand_id) WHERE status = 'PENDING';

-- un paiement vise une réservation, une campagne, un pourboire/bonus OU un abonnement
ALTER TABLE payments ADD COLUMN subscription_id UUID REFERENCES brand_subscriptions (id);
ALTER TABLE payments ADD COLUMN fee_percent NUMERIC(6, 3) CHECK (fee_percent IS NULL OR (fee_percent >= 0 AND fee_percent <= 100));
ALTER TABLE payments DROP CONSTRAINT chk_payments_one_target;
ALTER TABLE payments ADD CONSTRAINT chk_payments_one_target CHECK (
    (CASE WHEN booking_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN ugc_campaign_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN gratuity_id IS NULL THEN 0 ELSE 1 END)
    + (CASE WHEN subscription_id IS NULL THEN 0 ELSE 1 END) = 1);
CREATE UNIQUE INDEX uq_payments_subscription ON payments (subscription_id) WHERE subscription_id IS NOT NULL AND status <> 'FAILED';
CREATE INDEX idx_payments_subscription ON payments (subscription_id);
