-- Montants à 3 décimales : le dinar tunisien (TND) se divise en 1000 millimes ; l'euro en garde 2 (12,34 → 12,340).
-- Toutes les colonnes d'argent sont en NUMERIC(12,2) : on les élargit en NUMERIC(12,3) sans perte (ajout d'une décimale).
-- Les pourcentages et notes (NUMERIC(5,2), NUMERIC(3,2)) ne sont pas touchés.
-- La précision réelle d'un montant est vérifiée par le service selon sa devise (Currencies / Cents) : un montant en euro
-- avec 3 décimales est refusé (422 AMOUNT_PRECISION_INVALID), jamais arrondi en silence.
DO $$
DECLARE
    col RECORD;
BEGIN
    FOR col IN
        SELECT table_name, column_name
        FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND data_type = 'numeric'
          AND numeric_precision = 12
          AND numeric_scale = 2
          AND table_name <> 'flyway_schema_history'
    LOOP
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I TYPE NUMERIC(12, 3)', col.table_name, col.column_name);
    END LOOP;
END $$;
