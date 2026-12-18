-- Historique des changements d'état de la place de marché (missions, candidatures, services au forfait, devis).
-- Écrit par MarketplaceStateMachines, la seule classe qui change ces statuts : une ligne par transition, jamais modifiée
-- ni supprimée (déclencheur). Les enregistrements créés avant cette migration n'ont pas d'historique : la première ligne
-- d'une entité ancienne est donc sa première transition après la mise en service, avec son état d'origine en from_status.
CREATE TABLE marketplace_status_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(12) NOT NULL CHECK (entity_type IN ('JOB', 'APPLICATION', 'GIG', 'QUOTE')),
    entity_id   UUID        NOT NULL,
    from_status VARCHAR(12),
    to_status   VARCHAR(12) NOT NULL,
    changed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_marketplace_status_history_entity ON marketplace_status_history (entity_type, entity_id, changed_at);

CREATE FUNCTION forbid_marketplace_history_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'marketplace_status_history is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_marketplace_status_history_append_only
    BEFORE UPDATE OR DELETE ON marketplace_status_history
    FOR EACH ROW EXECUTE FUNCTION forbid_marketplace_history_mutation();
CREATE TRIGGER trg_marketplace_status_history_no_truncate
    BEFORE TRUNCATE ON marketplace_status_history
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_marketplace_history_mutation();
