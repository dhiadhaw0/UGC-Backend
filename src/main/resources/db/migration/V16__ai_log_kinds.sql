-- V16 : le journal des prédictions IA (ai_prediction_logs) couvre aussi la prévision de vues et l'optimisation de shortlist.
--   kind : SCORE, BRIEF (V11) + VIEWS (une ligne par créateur prévu) + OPTIMIZE (une ligne par appel d'optimisation).
-- Extension de la contrainte CHECK : aucune valeur existante modifiée.

DO $$
DECLARE
    constraint_name text;
BEGIN
    SELECT conname INTO constraint_name
      FROM pg_constraint
     WHERE conrelid = 'ai_prediction_logs'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%BRIEF%';
    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE ai_prediction_logs DROP CONSTRAINT %I', constraint_name);
    END IF;
END $$;
ALTER TABLE ai_prediction_logs ADD CONSTRAINT chk_ai_prediction_logs_kind CHECK (kind IN ('SCORE', 'BRIEF', 'VIEWS', 'OPTIMIZE'));
