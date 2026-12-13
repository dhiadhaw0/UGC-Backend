-- Témoignages affichés sur l'accueil public. Saisis et publiés par l'admin, jamais générés.
-- Un témoignage ne peut être publié que si l'accord de la personne (citation + photo) a été confirmé.

CREATE TABLE testimonials (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    language           VARCHAR(2)   NOT NULL CHECK (language IN ('fr', 'en', 'ar')),
    kind               VARCHAR(10)  NOT NULL CHECK (kind IN ('BRAND', 'CREATOR')),
    author_name        VARCHAR(120) NOT NULL,
    author_label       VARCHAR(160),
    quote              VARCHAR(500) NOT NULL,
    photo_url          VARCHAR(500) CHECK (photo_url IS NULL OR photo_url LIKE 'https://%'),
    consent_confirmed  BOOLEAN      NOT NULL DEFAULT FALSE,
    published          BOOLEAN      NOT NULL DEFAULT FALSE,
    sort_order         INTEGER      NOT NULL DEFAULT 100 CHECK (sort_order BETWEEN 0 AND 100000),
    published_at       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ,
    CONSTRAINT ck_testimonials_consent CHECK (NOT published OR consent_confirmed)
);
CREATE INDEX idx_testimonials_public ON testimonials (language, sort_order) WHERE published AND deleted_at IS NULL;
