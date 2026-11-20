-- V14 : modération de contenu, pièces jointes du chat passant par le stockage analysé, chat de campagne UGC.
--   * messages.storage_key : une pièce jointe est un fichier de la table `files` (analyse antivirus), plus une URL libre ;
--     hidden_at / hidden_by / hidden_reason : message retiré par la modération (la ligne est conservée pour l'audit) ;
--   * conversations : booking_id devient nullable ; une conversation appartient soit à un booking, soit à une campagne UGC
--     (CHECK « exactement un des deux », comme payments pour booking_id / ugc_campaign_id) ;
--   * content_reports : signalements d'utilisateurs, traités par un administrateur.

ALTER TABLE messages
    ADD COLUMN storage_key   VARCHAR(500),
    ADD COLUMN hidden_at     TIMESTAMPTZ,
    ADD COLUMN hidden_by     UUID REFERENCES users (id),
    ADD COLUMN hidden_reason VARCHAR(500);
CREATE INDEX idx_messages_hidden_by ON messages (hidden_by) WHERE hidden_by IS NOT NULL;
CREATE INDEX idx_messages_storage_key ON messages (storage_key) WHERE storage_key IS NOT NULL;

ALTER TABLE conversations ALTER COLUMN booking_id DROP NOT NULL;
ALTER TABLE conversations
    ADD CONSTRAINT chk_conversations_one_parent CHECK ((booking_id IS NULL) <> (ugc_campaign_id IS NULL));
CREATE UNIQUE INDEX uq_conversations_ugc_campaign ON conversations (ugc_campaign_id) WHERE ugc_campaign_id IS NOT NULL;

CREATE TABLE content_reports (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_id     UUID          NOT NULL REFERENCES users (id),
    target_type     VARCHAR(20)   NOT NULL CHECK (target_type IN ('MESSAGE', 'PORTFOLIO_ITEM')),
    target_id       UUID          NOT NULL,
    reason          VARCHAR(20)   NOT NULL CHECK (reason IN ('SPAM', 'HARASSMENT', 'INAPPROPRIATE', 'ILLEGAL', 'OTHER')),
    details         VARCHAR(1000),
    status          VARCHAR(10)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ACTIONED', 'DISMISSED')),
    resolved_by     UUID REFERENCES users (id),
    resolution_note VARCHAR(1000),
    resolved_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ
);
CREATE INDEX idx_content_reports_status ON content_reports (status, created_at);
CREATE INDEX idx_content_reports_reporter ON content_reports (reporter_id);
CREATE INDEX idx_content_reports_resolved_by ON content_reports (resolved_by) WHERE resolved_by IS NOT NULL;
CREATE INDEX idx_content_reports_target ON content_reports (target_type, target_id);
-- un même utilisateur ne signale pas deux fois le même contenu tant que le premier signalement est ouvert
CREATE UNIQUE INDEX uq_content_reports_open ON content_reports (reporter_id, target_type, target_id) WHERE status = 'OPEN';
