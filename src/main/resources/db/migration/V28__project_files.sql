-- Fichiers partagés d'un projet : un fichier logique (nom), plusieurs versions envoyées dans le stockage (antivirus
-- comme les autres fichiers), et des commentaires par version, avec une position facultative (seconde d'une vidéo).

ALTER TABLE files DROP CONSTRAINT IF EXISTS files_purpose_check;
ALTER TABLE files ADD CONSTRAINT files_purpose_check
    CHECK (purpose IN ('PORTFOLIO', 'DELIVERY', 'UGC_DELIVERABLE', 'CHAT', 'PROJECT'));

CREATE TABLE project_files (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id UUID         NOT NULL REFERENCES bookings (id),
    name       VARCHAR(160) NOT NULL,
    created_by UUID         NOT NULL REFERENCES users (id),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);
CREATE INDEX idx_project_files_booking ON project_files (booking_id);
CREATE INDEX idx_project_files_created_by ON project_files (created_by);
CREATE UNIQUE INDEX uq_project_files_name ON project_files (booking_id, lower(name)) WHERE deleted_at IS NULL;

CREATE TABLE project_file_versions (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    file_id        UUID         NOT NULL REFERENCES project_files (id),
    version_number INTEGER      NOT NULL CHECK (version_number >= 1),
    storage_key    VARCHAR(500) NOT NULL,
    mime_type      VARCHAR(100) NOT NULL,
    media_type     VARCHAR(20)  NOT NULL,
    size_bytes     BIGINT       NOT NULL CHECK (size_bytes > 0),
    note           VARCHAR(500),
    uploaded_by    UUID         NOT NULL REFERENCES users (id),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE INDEX idx_project_file_versions_file ON project_file_versions (file_id);
CREATE INDEX idx_project_file_versions_uploaded_by ON project_file_versions (uploaded_by);
CREATE UNIQUE INDEX uq_project_file_versions_number ON project_file_versions (file_id, version_number) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_project_file_versions_key ON project_file_versions (storage_key) WHERE deleted_at IS NULL;

CREATE TABLE project_file_comments (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id     UUID        NOT NULL REFERENCES project_file_versions (id),
    author_user_id UUID        NOT NULL REFERENCES users (id),
    message        TEXT        NOT NULL CHECK (char_length(message) BETWEEN 1 AND 1000),
    timecode_ms    INTEGER CHECK (timecode_ms IS NULL OR timecode_ms >= 0),
    resolved_at    TIMESTAMPTZ,
    resolved_by    UUID REFERENCES users (id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE INDEX idx_project_file_comments_version ON project_file_comments (version_id);
CREATE INDEX idx_project_file_comments_author ON project_file_comments (author_user_id);
CREATE INDEX idx_project_file_comments_resolved_by ON project_file_comments (resolved_by);
