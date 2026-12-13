-- Date de la première validation d'un créateur : sert à estimer, sur les validations récentes, le délai que la plateforme met
-- à examiner un profil. Les créateurs déjà validés n'ont pas de date (NULL) : on ne l'invente pas.
ALTER TABLE creators ADD COLUMN verified_at TIMESTAMPTZ;
