-- Rôles d'administration (SUPER, SUPPORT, FINANCE, MODERATION) et historique des changements d'état d'un compte.
-- NULL = SUPER (rétrocompatibilité : un administrateur créé avant cette migration ou par amorçage garde tous les droits).
ALTER TABLE users ADD COLUMN admin_role VARCHAR(12)
    CHECK (admin_role IS NULL OR admin_role IN ('SUPER', 'SUPPORT', 'FINANCE', 'MODERATION'));
UPDATE users SET admin_role = 'SUPER' WHERE user_type = 'ADMIN';
ALTER TABLE users ADD CONSTRAINT ck_users_admin_role_admins_only
    CHECK (admin_role IS NULL OR user_type = 'ADMIN');

-- Une ligne par suspension / réactivation (jamais modifiée) : qui, quand, pourquoi.
CREATE TABLE user_status_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID         NOT NULL REFERENCES users (id),
    from_status VARCHAR(20)  NOT NULL CHECK (from_status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    to_status   VARCHAR(20)  NOT NULL CHECK (to_status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    reason      VARCHAR(1000),
    actor_id    UUID         NOT NULL REFERENCES users (id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_user_status_history_user ON user_status_history (user_id, created_at DESC);
CREATE INDEX idx_user_status_history_actor ON user_status_history (actor_id);

CREATE OR REPLACE FUNCTION user_status_history_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'user_status_history is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_user_status_history_immutable
    BEFORE UPDATE OR DELETE ON user_status_history
    FOR EACH ROW EXECUTE FUNCTION user_status_history_immutable();
