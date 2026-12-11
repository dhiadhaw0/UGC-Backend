-- Tableau de projet d'une réservation : jalons (avec fil de validation), tâches, rappels d'échéance.
-- Participants : la marque de la réservation et les créateurs ACCEPTED ; l'admin lit seulement.

CREATE TABLE project_milestones (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id       UUID         NOT NULL REFERENCES bookings (id),
    title            VARCHAR(120) NOT NULL,
    description      TEXT,
    due_date         DATE,
    status           VARCHAR(20)  NOT NULL DEFAULT 'PLANNED'
        CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'SUBMITTED', 'CHANGES_REQUESTED', 'APPROVED')),
    reminder_sent_at TIMESTAMPTZ,
    created_by       UUID         NOT NULL REFERENCES users (id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at       TIMESTAMPTZ,
    CONSTRAINT chk_milestone_description CHECK (description IS NULL OR char_length(description) <= 1000)
);
CREATE INDEX idx_project_milestones_booking ON project_milestones (booking_id);
CREATE INDEX idx_project_milestones_created_by ON project_milestones (created_by);
CREATE INDEX idx_project_milestones_due ON project_milestones (due_date) WHERE deleted_at IS NULL AND status <> 'APPROVED';

CREATE TABLE project_tasks (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id          UUID         NOT NULL REFERENCES bookings (id),
    milestone_id        UUID REFERENCES project_milestones (id),
    title               VARCHAR(120) NOT NULL,
    description         TEXT,
    assignee_creator_id UUID REFERENCES creators (id),
    due_date            DATE,
    status              VARCHAR(10)  NOT NULL DEFAULT 'TODO' CHECK (status IN ('TODO', 'DOING', 'DONE')),
    reminder_sent_at    TIMESTAMPTZ,
    created_by          UUID         NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT chk_task_description CHECK (description IS NULL OR char_length(description) <= 1000)
);
CREATE INDEX idx_project_tasks_booking ON project_tasks (booking_id);
CREATE INDEX idx_project_tasks_milestone ON project_tasks (milestone_id);
CREATE INDEX idx_project_tasks_assignee ON project_tasks (assignee_creator_id);
CREATE INDEX idx_project_tasks_created_by ON project_tasks (created_by);
CREATE INDEX idx_project_tasks_due ON project_tasks (due_date) WHERE deleted_at IS NULL AND status <> 'DONE';

-- Fil de validation d'un jalon : soumissions, décisions de la marque et commentaires, dans l'ordre.
CREATE TABLE milestone_events (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id   UUID        NOT NULL REFERENCES project_milestones (id),
    author_user_id UUID        NOT NULL REFERENCES users (id),
    kind           VARCHAR(20) NOT NULL CHECK (kind IN ('SUBMITTED', 'APPROVED', 'CHANGES_REQUESTED', 'COMMENT')),
    message        TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ,
    CONSTRAINT chk_milestone_event_message CHECK (message IS NULL OR char_length(message) <= 1000)
);
CREATE INDEX idx_milestone_events_milestone ON milestone_events (milestone_id);
CREATE INDEX idx_milestone_events_author ON milestone_events (author_user_id);
