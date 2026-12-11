-- Contrats de cession des droits d'utilisation, par créateur de la réservation.
-- Cycle : DRAFT (la marque prépare) → PROPOSED (la marque signe : contenu gelé, empreinte SHA-256) → SIGNED (le créateur
-- signe) ou DECLINED (refus motivé) ; WITHDRAWN si la marque retire sa proposition. Toute modification = nouvelle version.
-- La signature est une acceptation électronique simple (nom saisi, horodatage, empreinte du contenu) : ce n'est PAS une
-- signature électronique qualifiée ; à faire valider par un juriste avant tout usage commercial.

CREATE TABLE contract_templates (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(40)  NOT NULL,
    language   VARCHAR(2)   NOT NULL CHECK (language IN ('fr', 'en')),
    title      VARCHAR(160) NOT NULL,
    body       TEXT         NOT NULL CHECK (char_length(body) BETWEEN 20 AND 20000),
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_contract_templates_code ON contract_templates (code, language) WHERE deleted_at IS NULL;

CREATE TABLE booking_contracts (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id         UUID          NOT NULL REFERENCES bookings (id),
    creator_id         UUID          NOT NULL REFERENCES creators (id),
    template_id        UUID REFERENCES contract_templates (id),
    language           VARCHAR(2)    NOT NULL CHECK (language IN ('fr', 'en')),
    title              VARCHAR(160)  NOT NULL,
    body               TEXT          NOT NULL,
    territory_codes    VARCHAR(200),
    perpetual          BOOLEAN       NOT NULL DEFAULT FALSE,
    usage_months       INTEGER CHECK (usage_months IS NULL OR usage_months BETWEEN 1 AND 600),
    exclusivity_months INTEGER       NOT NULL DEFAULT 0 CHECK (exclusivity_months BETWEEN 0 AND 120),
    exclusivity_note   VARCHAR(300),
    fee                NUMERIC(12, 3) NOT NULL CHECK (fee >= 0),
    currency           CHAR(3)       NOT NULL,
    status             VARCHAR(10)   NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'PROPOSED', 'SIGNED', 'DECLINED', 'WITHDRAWN')),
    version            INTEGER       NOT NULL DEFAULT 1 CHECK (version >= 1),
    content_hash       CHAR(64),
    proposed_at        TIMESTAMPTZ,
    decline_reason     VARCHAR(1000),
    declined_at        TIMESTAMPTZ,
    created_by         UUID          NOT NULL REFERENCES users (id),
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ,
    CONSTRAINT chk_contract_duration CHECK ((perpetual AND usage_months IS NULL) OR (NOT perpetual AND usage_months IS NOT NULL)),
    CONSTRAINT chk_contract_frozen CHECK (status = 'DRAFT' OR content_hash IS NOT NULL)
);
CREATE INDEX idx_booking_contracts_booking ON booking_contracts (booking_id);
CREATE INDEX idx_booking_contracts_creator ON booking_contracts (creator_id);
CREATE INDEX idx_booking_contracts_template ON booking_contracts (template_id);
CREATE INDEX idx_booking_contracts_created_by ON booking_contracts (created_by);
-- un seul contrat « vivant » par créateur et par réservation ; un contrat refusé ou retiré libère la place
CREATE UNIQUE INDEX uq_booking_contracts_live ON booking_contracts (booking_id, creator_id)
    WHERE deleted_at IS NULL AND status IN ('DRAFT', 'PROPOSED', 'SIGNED');

CREATE TABLE contract_usage_scopes (
    contract_id UUID        NOT NULL REFERENCES booking_contracts (id),
    scope       VARCHAR(20) NOT NULL,
    PRIMARY KEY (contract_id, scope)
);

CREATE TABLE contract_signatures (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id  UUID         NOT NULL REFERENCES booking_contracts (id),
    user_id      UUID         NOT NULL REFERENCES users (id),
    role         VARCHAR(10)  NOT NULL CHECK (role IN ('BRAND', 'CREATOR')),
    signed_name  VARCHAR(160) NOT NULL,
    content_hash CHAR(64)     NOT NULL,
    signed_at    TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_contract_signatures_role ON contract_signatures (contract_id, role) WHERE deleted_at IS NULL;
CREATE INDEX idx_contract_signatures_user ON contract_signatures (user_id);

INSERT INTO contract_templates (code, language, title, body) VALUES
('USAGE_RIGHTS', 'fr', 'Cession des droits d''utilisation',
$$CONTRAT DE CESSION DES DROITS D'UTILISATION

Entre {{BRAND_NAME}} (« la Marque ») et {{CREATOR_NAME}} (« le Créateur »).
Projet : {{BOOKING_TITLE}}.

Article 1 - Objet
Le Créateur cède à la Marque, pour les contenus livrés dans le cadre du projet, un droit d'utilisation non transférable sur les supports suivants : {{USAGE_SCOPES}}.

Article 2 - Territoire
{{TERRITORY}}

Article 3 - Durée
{{USAGE_DURATION}}

Article 4 - Exclusivité
{{EXCLUSIVITY}}

Article 5 - Rémunération
La cession est consentie moyennant la rémunération convenue pour la réservation, soit {{FEE}}, versée par l'intermédiaire de la plateforme (séquestre).

Article 6 - Droit moral
Le Créateur conserve son droit à la paternité de l'œuvre. La Marque s'interdit toute modification qui dénaturerait l'œuvre.

Article 7 - Garanties
Le Créateur garantit être l'auteur des contenus livrés et détenir les autorisations nécessaires (musique, personnes filmées, lieux).

Article 8 - Droit applicable
Le présent contrat est soumis au droit tunisien.

Établi le {{DATE}}.$$),
('USAGE_RIGHTS', 'en', 'Usage rights licence',
$$USAGE RIGHTS LICENCE AGREEMENT

Between {{BRAND_NAME}} ("the Brand") and {{CREATOR_NAME}} ("the Creator").
Project: {{BOOKING_TITLE}}.

Article 1 - Purpose
The Creator grants the Brand, for the content delivered under the project, a non-transferable right of use on the following media: {{USAGE_SCOPES}}.

Article 2 - Territory
{{TERRITORY}}

Article 3 - Duration
{{USAGE_DURATION}}

Article 4 - Exclusivity
{{EXCLUSIVITY}}

Article 5 - Fee
The licence is granted in return for the fee agreed for the booking, i.e. {{FEE}}, paid through the platform (escrow).

Article 6 - Moral rights
The Creator keeps the right to be credited as the author. The Brand shall not modify the work in a way that would distort it.

Article 7 - Warranties
The Creator warrants being the author of the delivered content and holding the necessary clearances (music, people filmed, locations).

Article 8 - Governing law
This agreement is governed by Tunisian law.

Made on {{DATE}}.$$);
