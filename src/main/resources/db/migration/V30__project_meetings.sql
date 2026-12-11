-- Rendez-vous d'un projet (réunions, appels vidéo) entre la marque et les créateurs acceptés.
-- Le lien de visio est généré (salle à nom aléatoire) ou fourni par l'organisateur ; rappel une heure avant.

CREATE TABLE project_meetings (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id        UUID         NOT NULL REFERENCES bookings (id),
    organizer_user_id UUID         NOT NULL REFERENCES users (id),
    title             VARCHAR(120) NOT NULL,
    description       TEXT CHECK (description IS NULL OR char_length(description) <= 1000),
    starts_at         TIMESTAMPTZ  NOT NULL,
    duration_minutes  INTEGER      NOT NULL CHECK (duration_minutes BETWEEN 15 AND 480),
    meeting_url       VARCHAR(500) NOT NULL,
    status            VARCHAR(10)  NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED', 'CANCELLED')),
    reminder_sent_at  TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMPTZ
);
CREATE INDEX idx_project_meetings_booking ON project_meetings (booking_id);
CREATE INDEX idx_project_meetings_organizer ON project_meetings (organizer_user_id);
CREATE INDEX idx_project_meetings_start ON project_meetings (starts_at) WHERE deleted_at IS NULL AND status = 'SCHEDULED';

CREATE TABLE meeting_attendees (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    meeting_id   UUID        NOT NULL REFERENCES project_meetings (id),
    user_id      UUID        NOT NULL REFERENCES users (id),
    response     VARCHAR(10) NOT NULL DEFAULT 'INVITED' CHECK (response IN ('INVITED', 'ACCEPTED', 'DECLINED')),
    responded_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_meeting_attendees ON meeting_attendees (meeting_id, user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_meeting_attendees_user ON meeting_attendees (user_id);
