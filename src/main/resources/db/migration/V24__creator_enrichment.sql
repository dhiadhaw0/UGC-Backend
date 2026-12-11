-- Profils créateurs enrichis : compétences, langues, secteurs, vidéo de présentation, délai habituel,
-- certifications et études de cas. Le taux de réussite, le temps de réponse et les badges ne sont PAS stockés :
-- ils sont calculés par le serveur à partir des réservations (jamais saisis par le créateur).

ALTER TABLE creators
    ADD COLUMN intro_video_url VARCHAR(500),
    ADD COLUMN turnaround_days INTEGER CHECK (turnaround_days IS NULL OR turnaround_days BETWEEN 1 AND 365);

CREATE TABLE creator_skills (
    creator_id UUID         NOT NULL REFERENCES creators (id),
    skill      VARCHAR(40)  NOT NULL,
    PRIMARY KEY (creator_id, skill)
);
CREATE INDEX idx_creator_skills_skill ON creator_skills (lower(skill));

CREATE TABLE creator_languages (
    creator_id UUID        NOT NULL REFERENCES creators (id),
    language   VARCHAR(2)  NOT NULL CHECK (language ~ '^[a-z]{2}$'),
    PRIMARY KEY (creator_id, language)
);
CREATE INDEX idx_creator_languages_language ON creator_languages (language);

CREATE TABLE creator_sectors (
    creator_id UUID        NOT NULL REFERENCES creators (id),
    sector     VARCHAR(30) NOT NULL,
    PRIMARY KEY (creator_id, sector)
);
CREATE INDEX idx_creator_sectors_sector ON creator_sectors (sector);

CREATE TABLE creator_certifications (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id     UUID         NOT NULL REFERENCES creators (id),
    name           VARCHAR(120) NOT NULL,
    issuer         VARCHAR(120),
    year           INTEGER CHECK (year IS NULL OR year BETWEEN 1970 AND 2100),
    credential_url VARCHAR(500),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE INDEX idx_creator_certifications_creator ON creator_certifications (creator_id);

CREATE TABLE creator_case_studies (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    creator_id  UUID         NOT NULL REFERENCES creators (id),
    title       VARCHAR(120) NOT NULL,
    client_name VARCHAR(120),
    challenge   TEXT,
    solution    TEXT,
    result      TEXT,
    link_url    VARCHAR(500),
    position    INTEGER      NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT chk_case_study_lengths CHECK (
        (challenge IS NULL OR char_length(challenge) <= 1000)
        AND (solution IS NULL OR char_length(solution) <= 1000)
        AND (result IS NULL OR char_length(result) <= 1000))
);
CREATE INDEX idx_creator_case_studies_creator ON creator_case_studies (creator_id);
