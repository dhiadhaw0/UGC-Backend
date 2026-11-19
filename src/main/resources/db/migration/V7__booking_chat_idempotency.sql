-- V7 : Groupes D (booking) et E (chat) + clés d'idempotence.
-- Ajouts par rapport à la spec : booking_members.replaced_by_member_id, version ;
-- conversation_participants.id (clé de substitution, unicité (conversation_id, user_id)) ; idempotency_keys.

CREATE TABLE bookings (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brief_id             UUID           NOT NULL REFERENCES briefs (id),
    brand_id             UUID           NOT NULL REFERENCES brands (id),
    suggested_team_id    UUID REFERENCES suggested_teams (id),
    campaign_proposal_id UUID REFERENCES campaign_proposals (id),
    booking_mode         VARCHAR(20)    NOT NULL CHECK (booking_mode IN ('BUILD', 'SUGGEST', 'CURATED')),
    status               VARCHAR(20)    NOT NULL DEFAULT 'PENDING' CHECK (status IN
        ('PENDING', 'CONFIRMED', 'IN_PROGRESS', 'DELIVERED', 'COMPLETED', 'CANCELLED', 'DISPUTED')),
    total_cost           NUMERIC(12, 2) NOT NULL CHECK (total_cost >= 0),
    currency             CHAR(3)        NOT NULL DEFAULT 'EUR',
    platform_fee         NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (platform_fee >= 0),
    shoot_date           DATE,
    shoot_location       VARCHAR(200),
    notes                TEXT,
    version              BIGINT         NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at           TIMESTAMPTZ,
    -- une proposition : soit une équipe, soit une proposition de campagne
    CONSTRAINT chk_bookings_one_source CHECK ((suggested_team_id IS NOT NULL) <> (campaign_proposal_id IS NOT NULL))
);
CREATE INDEX idx_bookings_brand_status ON bookings (brand_id, status);
CREATE INDEX idx_bookings_brief_id ON bookings (brief_id);
-- un seul booking par proposition (idempotence de la création)
CREATE UNIQUE INDEX uq_bookings_suggested_team ON bookings (suggested_team_id) WHERE suggested_team_id IS NOT NULL;
CREATE UNIQUE INDEX uq_bookings_campaign_proposal ON bookings (campaign_proposal_id) WHERE campaign_proposal_id IS NOT NULL;

CREATE TABLE booking_members (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id              UUID           NOT NULL REFERENCES bookings (id),
    creator_id              UUID           NOT NULL REFERENCES creators (id),
    role                    VARCHAR(20)    NOT NULL CHECK (role IN
        ('PHOTOGRAPHER', 'VIDEOGRAPHER', 'MODEL', 'MUA', 'STYLIST', 'DA', 'AUDIO', 'EDITOR', 'PRODUCER', 'UGC_CREATOR', 'STUDIO')),
    rate                    NUMERIC(12, 2) NOT NULL CHECK (rate >= 0),
    invite_status           VARCHAR(20)    NOT NULL DEFAULT 'INVITED' CHECK (invite_status IN
        ('INVITED', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    responded_at            TIMESTAMPTZ,
    expires_at              TIMESTAMPTZ,
    replaced_by_member_id   UUID REFERENCES booking_members (id),
    version                 BIGINT         NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ    NOT NULL DEFAULT now(),
    deleted_at              TIMESTAMPTZ,
    CONSTRAINT uq_booking_members UNIQUE (booking_id, creator_id, role)
);
CREATE INDEX idx_booking_members_creator ON booking_members (creator_id, invite_status);
CREATE INDEX idx_booking_members_expiry ON booking_members (invite_status, expires_at);

CREATE TABLE booking_status_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id  UUID        NOT NULL REFERENCES bookings (id),
    from_status VARCHAR(20),
    to_status   VARCHAR(20) NOT NULL,
    changed_by  UUID,
    reason      TEXT,
    changed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_booking_status_history_booking ON booking_status_history (booking_id, changed_at);

CREATE TABLE conversations (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id      UUID        NOT NULL REFERENCES bookings (id),
    ugc_campaign_id UUID, -- clé étrangère ajoutée avec les campagnes UGC (phase 7)
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_conversations_booking_id ON conversations (booking_id);

CREATE TABLE conversation_participants (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID        NOT NULL REFERENCES conversations (id),
    user_id         UUID        NOT NULL REFERENCES users (id),
    joined_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_read_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ,
    CONSTRAINT uq_conversation_participants UNIQUE (conversation_id, user_id)
);
CREATE INDEX idx_conversation_participants_user ON conversation_participants (user_id);

CREATE TABLE messages (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID        NOT NULL REFERENCES conversations (id),
    sender_id       UUID REFERENCES users (id), -- NULL pour les messages SYSTEM
    content         TEXT,
    message_type    VARCHAR(10) NOT NULL CHECK (message_type IN ('TEXT', 'FILE', 'SYSTEM')),
    file_url        VARCHAR(600),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ
);
CREATE INDEX idx_messages_conversation_created ON messages (conversation_id, created_at DESC);

-- Idempotence des opérations sensibles (création de booking, paiement, remboursement).
CREATE TABLE idempotency_keys (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID         NOT NULL,
    scope         VARCHAR(100) NOT NULL,
    idem_key      VARCHAR(200) NOT NULL,
    request_hash  VARCHAR(64)  NOT NULL,
    response_body TEXT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_idempotency_keys UNIQUE (user_id, scope, idem_key)
);
