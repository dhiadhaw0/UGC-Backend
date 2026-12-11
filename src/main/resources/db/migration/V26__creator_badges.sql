-- Badges de confiance, recalculés par le serveur (BadgePolicy) à intervalle régulier pour pouvoir filtrer la recherche.
-- La page d'un créateur, elle, recalcule toujours à la lecture : ces lignes ne servent qu'au filtre.
CREATE TABLE creator_badges (
    creator_id UUID        NOT NULL REFERENCES creators (id),
    badge      VARCHAR(30) NOT NULL,
    PRIMARY KEY (creator_id, badge)
);
CREATE INDEX idx_creator_badges_badge ON creator_badges (badge);
