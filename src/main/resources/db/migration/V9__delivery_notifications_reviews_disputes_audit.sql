-- V9 : Groupes G (livraison) et I (notifications, avis, litiges, audit).
-- Ajouts par rapport à la spec : users.locale ; notification_preferences.id (clé de substitution, unicité user/canal/type) ;
-- deliveries.version ; pas de table `files` ni d'antivirus pour l'instant.

ALTER TABLE users ADD COLUMN locale VARCHAR(2) NOT NULL DEFAULT 'fr' CHECK (locale IN ('fr', 'en'));

CREATE TABLE deliveries (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id     UUID        NOT NULL REFERENCES bookings (id),
    creator_id     UUID        NOT NULL REFERENCES creators (id),
    status         VARCHAR(30) NOT NULL DEFAULT 'PENDING' CHECK (status IN
        ('PENDING', 'UPLOADED', 'UNDER_REVIEW', 'APPROVED', 'REVISION_REQUESTED')),
    submitted_at   TIMESTAMPTZ,
    reviewed_at    TIMESTAMPTZ,
    review_comment TEXT,
    revision_count INT         NOT NULL DEFAULT 0 CHECK (revision_count >= 0),
    last_reminder_hours INT,
    version        BIGINT      NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_deliveries_booking_creator ON deliveries (booking_id, creator_id);
CREATE INDEX idx_deliveries_booking_status ON deliveries (booking_id, status);
CREATE INDEX idx_deliveries_status_submitted ON deliveries (status, submitted_at);

CREATE TABLE delivery_files (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    delivery_id  UUID         NOT NULL REFERENCES deliveries (id),
    file_url     VARCHAR(600) NOT NULL,
    storage_key  VARCHAR(500) NOT NULL,
    file_type    VARCHAR(10)  NOT NULL CHECK (file_type IN ('DRAFT', 'FINAL', 'RAW')),
    media_type   VARCHAR(20)  NOT NULL CHECK (media_type IN ('IMAGE', 'VIDEO', 'AUDIO', 'DOCUMENT')),
    size_bytes   BIGINT       NOT NULL CHECK (size_bytes > 0),
    uploaded_at  TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);
CREATE INDEX idx_delivery_files_delivery_id ON delivery_files (delivery_id);
CREATE UNIQUE INDEX uq_delivery_files_storage_key ON delivery_files (storage_key);

CREATE TABLE notifications (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         NOT NULL REFERENCES users (id),
    type       VARCHAR(50)  NOT NULL,
    title      VARCHAR(200) NOT NULL,
    body       VARCHAR(1000),
    data       JSONB,
    read_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE INDEX idx_notifications_user_read ON notifications (user_id, read_at);
CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC);

CREATE TABLE notification_preferences (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users (id),
    channel    VARCHAR(10) NOT NULL CHECK (channel IN ('PUSH', 'EMAIL', 'IN_APP')),
    type       VARCHAR(50) NOT NULL,
    enabled    BOOLEAN     NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_notification_preferences UNIQUE (user_id, channel, type)
);

CREATE TABLE device_tokens (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID         NOT NULL REFERENCES users (id),
    token        VARCHAR(500) NOT NULL,
    platform     VARCHAR(10)  NOT NULL CHECK (platform IN ('IOS', 'ANDROID', 'WEB')),
    last_seen_at TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_device_tokens_token ON device_tokens (token);
CREATE INDEX idx_device_tokens_user ON device_tokens (user_id);

CREATE TABLE reviews (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id  UUID        NOT NULL REFERENCES bookings (id),
    reviewer_id UUID        NOT NULL REFERENCES users (id),
    reviewee_id UUID        NOT NULL REFERENCES users (id),
    rating      INT         NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment     TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT uq_reviews UNIQUE (booking_id, reviewer_id, reviewee_id),
    CONSTRAINT chk_reviews_not_self CHECK (reviewer_id <> reviewee_id)
);
CREATE INDEX idx_reviews_reviewee ON reviews (reviewee_id);

CREATE TABLE disputes (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id  UUID        NOT NULL REFERENCES bookings (id),
    opened_by   UUID        NOT NULL REFERENCES users (id),
    reason      TEXT        NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN
        ('OPEN', 'UNDER_REVIEW', 'RESOLVED_BRAND', 'RESOLVED_CREATOR', 'SPLIT')),
    resolution  TEXT,
    resolved_by UUID REFERENCES users (id),
    resolved_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ
);
CREATE INDEX idx_disputes_status ON disputes (status);
-- un seul litige ouvert par booking
CREATE UNIQUE INDEX uq_disputes_open_booking ON disputes (booking_id) WHERE status IN ('OPEN', 'UNDER_REVIEW');

-- Journal d'audit des actions sensibles (append-only comme le grand livre).
CREATE TABLE audit_logs (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id    UUID,
    action      VARCHAR(100) NOT NULL,
    entity_type VARCHAR(50)  NOT NULL,
    entity_id   UUID,
    before      JSONB,
    after       JSONB,
    ip          VARCHAR(64),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created ON audit_logs (created_at DESC);

CREATE TRIGGER trg_audit_logs_append_only
    BEFORE UPDATE OR DELETE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();
