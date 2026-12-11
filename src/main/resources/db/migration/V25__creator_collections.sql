-- Découverte côté marque : créateurs favoris, listes sauvegardées et « récemment vus ». Données privées de la marque.

CREATE TABLE creator_favorites (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id   UUID        NOT NULL REFERENCES brands (id),
    creator_id UUID        NOT NULL REFERENCES creators (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_creator_favorites ON creator_favorites (brand_id, creator_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_creator_favorites_creator ON creator_favorites (creator_id);

CREATE TABLE creator_lists (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id   UUID        NOT NULL REFERENCES brands (id),
    name       VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_creator_lists_name ON creator_lists (brand_id, lower(name)) WHERE deleted_at IS NULL;

CREATE TABLE creator_list_members (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    list_id    UUID        NOT NULL REFERENCES creator_lists (id),
    creator_id UUID        NOT NULL REFERENCES creators (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_creator_list_members ON creator_list_members (list_id, creator_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_creator_list_members_creator ON creator_list_members (creator_id);

CREATE TABLE creator_viewings (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id   UUID        NOT NULL REFERENCES brands (id),
    creator_id UUID        NOT NULL REFERENCES creators (id),
    viewed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_creator_viewings ON creator_viewings (brand_id, creator_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_creator_viewings_creator ON creator_viewings (creator_id);
