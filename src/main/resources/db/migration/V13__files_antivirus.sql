-- V13 : table `files` (spec section 5) et analyse antivirus asynchrone.
--   * chaque fichier envoyé (portfolio, livraison, contenu UGC, pièce jointe) est enregistré ici avec son statut d'analyse :
--     PENDING (en attente) → CLEAN (téléchargeable) | INFECTED (objet supprimé) | ERROR (analyse impossible, à relancer) ;
--   * colonnes ajoutées à la spec : purpose, scan_signature, scan_attempts, scanned_at ;
--   * les fichiers déjà présents avant cette migration sont repris comme CLEAN (signature LEGACY) : ils ont été acceptés
--     avant l'existence de l'analyse et ne doivent pas bloquer les livraisons en cours.

CREATE TABLE files (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id       UUID         NOT NULL REFERENCES users (id),
    storage_key    VARCHAR(500) NOT NULL,
    mime_type      VARCHAR(100) NOT NULL,
    size_bytes     BIGINT       NOT NULL CHECK (size_bytes >= 0),
    purpose        VARCHAR(20)  NOT NULL CHECK (purpose IN ('PORTFOLIO', 'DELIVERY', 'UGC_DELIVERABLE', 'CHAT')),
    scan_status    VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (scan_status IN ('PENDING', 'CLEAN', 'INFECTED', 'ERROR')),
    scan_signature VARCHAR(200),
    scan_attempts  INT          NOT NULL DEFAULT 0 CHECK (scan_attempts >= 0),
    scanned_at     TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_files_storage_key ON files (storage_key);
CREATE INDEX idx_files_owner ON files (owner_id);
-- file de travail du scanner : seuls les fichiers à analyser
CREATE INDEX idx_files_to_scan ON files (created_at) WHERE scan_status = 'PENDING';
CREATE INDEX idx_files_status ON files (scan_status, created_at);

INSERT INTO files (owner_id, storage_key, mime_type, size_bytes, purpose, scan_status, scan_signature, scanned_at)
SELECT c.user_id, f.storage_key, 'application/octet-stream', f.size_bytes, 'DELIVERY', 'CLEAN', 'LEGACY', now()
  FROM delivery_files f
  JOIN deliveries d ON d.id = f.delivery_id
  JOIN creators c ON c.id = d.creator_id
ON CONFLICT (storage_key) DO NOTHING;

INSERT INTO files (owner_id, storage_key, mime_type, size_bytes, purpose, scan_status, scan_signature, scanned_at)
SELECT c.user_id, u.storage_key, 'application/octet-stream', u.size_bytes, 'UGC_DELIVERABLE', 'CLEAN', 'LEGACY', now()
  FROM ugc_deliverables u
  JOIN campaign_creators cc ON cc.id = u.campaign_creator_id
  JOIN creators c ON c.id = cc.creator_id
ON CONFLICT (storage_key) DO NOTHING;

INSERT INTO files (owner_id, storage_key, mime_type, size_bytes, purpose, scan_status, scan_signature, scanned_at)
SELECT c.user_id, p.storage_key, 'application/octet-stream', 0, 'PORTFOLIO', 'CLEAN', 'LEGACY', now()
  FROM creator_portfolio_items p
  JOIN creators c ON c.id = p.creator_id
ON CONFLICT (storage_key) DO NOTHING;
