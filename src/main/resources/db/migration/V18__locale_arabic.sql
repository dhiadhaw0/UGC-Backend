-- V18 : langue arabe (marché tunisien).
--   users.locale accepte désormais 'ar' en plus de 'fr' et 'en'. Aucune valeur existante n'est modifiée.
-- Extension de la contrainte CHECK créée en V9 (colonne VARCHAR(2), déjà assez large).

ALTER TABLE users DROP CONSTRAINT IF EXISTS users_locale_check;
ALTER TABLE users ADD CONSTRAINT users_locale_check CHECK (locale IN ('fr', 'en', 'ar'));
