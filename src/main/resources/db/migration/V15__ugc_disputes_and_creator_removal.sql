-- V15 : litiges de campagne UGC et retrait d'un créateur après activation.
--   * campaign_creators.status : nouvelle valeur REMOVED (créateur retiré de la campagne ; sa part du séquestre est remboursée
--     à la marque). Extension de l'énumération CreatorCampaignStatus, aucun nom existant modifié ;
--   * disputes : un litige porte soit sur un booking (booking_id), soit sur un créateur de campagne (campaign_creator_id) ;
--     CHECK « exactement un des deux », comme payments (booking_id / ugc_campaign_id) et conversations. Un litige de
--     campagne gèle la part de ce seul créateur (les autres créateurs continuent à livrer et à être payés).

DO $$
DECLARE
    constraint_name text;
BEGIN
    SELECT conname INTO constraint_name
      FROM pg_constraint
     WHERE conrelid = 'campaign_creators'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%REPLACED%';
    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE campaign_creators DROP CONSTRAINT %I', constraint_name);
    END IF;
END $$;
ALTER TABLE campaign_creators ADD CONSTRAINT chk_campaign_creators_status CHECK (status IN
    ('PENDING', 'ACCEPTED', 'DECLINED', 'REPLACED', 'DELIVERED', 'PAID', 'REMOVED'));

ALTER TABLE disputes ALTER COLUMN booking_id DROP NOT NULL;
ALTER TABLE disputes ADD COLUMN campaign_creator_id UUID REFERENCES campaign_creators (id);
ALTER TABLE disputes ADD CONSTRAINT chk_disputes_one_parent CHECK ((booking_id IS NULL) <> (campaign_creator_id IS NULL));
-- un seul litige ouvert par créateur de campagne ; l'index sert aussi de couverture de la clé étrangère
CREATE UNIQUE INDEX uq_disputes_open_campaign_creator ON disputes (campaign_creator_id)
    WHERE campaign_creator_id IS NOT NULL AND status IN ('OPEN', 'UNDER_REVIEW');
CREATE INDEX idx_disputes_campaign_creator ON disputes (campaign_creator_id) WHERE campaign_creator_id IS NOT NULL;
