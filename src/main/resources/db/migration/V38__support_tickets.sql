-- Support : tickets d'aide et demandes de médiation, avec un fil de messages avec l'équipe.
-- Un ticket appartient à celui qui l'ouvre ; l'équipe (admin) lit et répond à tous. Les messages ne sont jamais modifiés.

CREATE TABLE support_tickets (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    requester_id        UUID         NOT NULL REFERENCES users (id),
    category            VARCHAR(12)  NOT NULL CHECK (category IN ('GENERAL', 'PAYMENT', 'ACCOUNT', 'TECHNICAL', 'MEDIATION')),
    status              VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ANSWERED', 'CLOSED')),
    subject             VARCHAR(160) NOT NULL,
    booking_id          UUID REFERENCES bookings (id),
    last_message_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_staff_reply_at TIMESTAMPTZ,
    closed_at           TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT ck_support_mediation_booking CHECK (category <> 'MEDIATION' OR booking_id IS NOT NULL)
);
CREATE INDEX idx_support_tickets_requester ON support_tickets (requester_id, last_message_at DESC);
CREATE INDEX idx_support_tickets_status ON support_tickets (status, last_message_at);
CREATE UNIQUE INDEX uq_support_open_mediation ON support_tickets (requester_id, booking_id)
    WHERE category = 'MEDIATION' AND status <> 'CLOSED' AND deleted_at IS NULL;

CREATE TABLE support_messages (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id  UUID        NOT NULL REFERENCES support_tickets (id),
    author_id  UUID        NOT NULL REFERENCES users (id),
    staff      BOOLEAN     NOT NULL,
    body       TEXT        NOT NULL CHECK (char_length(body) BETWEEN 1 AND 4000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE INDEX idx_support_messages_ticket ON support_messages (ticket_id, created_at);

-- Clés étrangères indexées (IndexAuditIT) : suppression/consultation par réservation, messages par auteur.
CREATE INDEX idx_support_tickets_booking ON support_tickets (booking_id);
CREATE INDEX idx_support_messages_author ON support_messages (author_id);
