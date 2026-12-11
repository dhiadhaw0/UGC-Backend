-- Nouveaux métiers (stratégie, contenu, design, SEO, publicité, relations presse) :
-- l'enum CreativeRole passe de 11 à 19 valeurs. Chaque colonne de rôle porte un CHECK
-- qui énumère les valeurs : on les remplace toutes par la liste complète.
-- Les noms générés par PostgreSQL (<table>_<colonne>_check) sont retrouvés dans le
-- catalogue plutôt que supposés, pour ne pas dépendre de l'ordre historique des migrations.

DO $$
DECLARE
    target RECORD;
    old_name TEXT;
BEGIN
    FOR target IN
        SELECT * FROM (VALUES
            ('creators', 'primary_role'),
            ('creator_secondary_roles', 'role'),
            ('production_type_default_roles', 'role'),
            ('campaign_size_roles', 'role'),
            ('rate_ranges', 'role'),
            ('suggested_team_members', 'role'),
            ('booking_members', 'role'),
            ('job_posts', 'required_role'),
            ('gigs', 'role')
        ) AS t (table_name, column_name)
    LOOP
        FOR old_name IN
            SELECT c.conname
            FROM pg_constraint c
            JOIN pg_class r ON r.oid = c.conrelid
            JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey)
            WHERE c.contype = 'c'
              AND r.relname = target.table_name
              AND a.attname = target.column_name
              AND array_length(c.conkey, 1) = 1
              AND pg_get_constraintdef(c.oid) LIKE '%PHOTOGRAPHER%'
        LOOP
            EXECUTE format('ALTER TABLE %I DROP CONSTRAINT %I', target.table_name, old_name);
        END LOOP;

        EXECUTE format(
            'ALTER TABLE %I ADD CONSTRAINT %I CHECK (%I IN (%s))',
            target.table_name,
            'chk_' || target.table_name || '_' || target.column_name,
            target.column_name,
            '''PHOTOGRAPHER'', ''VIDEOGRAPHER'', ''MODEL'', ''MUA'', ''STYLIST'', ''DA'', ''AUDIO'', ''EDITOR'', '
            || '''PRODUCER'', ''UGC_CREATOR'', ''STUDIO'', '
            || '''MARKETING_STRATEGIST'', ''COMMUNITY_MANAGER'', ''COPYWRITER'', ''GRAPHIC_DESIGNER'', '
            || '''MOTION_DESIGNER'', ''SEO_SPECIALIST'', ''PAID_ADS'', ''PR_INFLUENCE''');
    END LOOP;
END $$;

-- Fourchettes de tarifs indicatives (EUR par mission) pour les nouveaux métiers.
INSERT INTO rate_ranges (role, budget_tier, min_rate, max_rate) VALUES
    ('MARKETING_STRATEGIST', 'BUDGET_FRIENDLY', 200, 500),  ('MARKETING_STRATEGIST', 'STANDARD', 500, 1200), ('MARKETING_STRATEGIST', 'PREMIUM', 1200, 3000),
    ('COMMUNITY_MANAGER',    'BUDGET_FRIENDLY', 150, 350),  ('COMMUNITY_MANAGER',    'STANDARD', 350,  800), ('COMMUNITY_MANAGER',    'PREMIUM',  800, 1800),
    ('COPYWRITER',           'BUDGET_FRIENDLY',  60, 150),  ('COPYWRITER',           'STANDARD', 150,  400), ('COPYWRITER',           'PREMIUM',  400, 1000),
    ('GRAPHIC_DESIGNER',     'BUDGET_FRIENDLY',  80, 200),  ('GRAPHIC_DESIGNER',     'STANDARD', 200,  500), ('GRAPHIC_DESIGNER',     'PREMIUM',  500, 1200),
    ('MOTION_DESIGNER',      'BUDGET_FRIENDLY', 120, 300),  ('MOTION_DESIGNER',      'STANDARD', 300,  700), ('MOTION_DESIGNER',      'PREMIUM',  700, 1600),
    ('SEO_SPECIALIST',       'BUDGET_FRIENDLY', 150, 400),  ('SEO_SPECIALIST',       'STANDARD', 400,  900), ('SEO_SPECIALIST',       'PREMIUM',  900, 2200),
    ('PAID_ADS',             'BUDGET_FRIENDLY', 150, 400),  ('PAID_ADS',             'STANDARD', 400,  900), ('PAID_ADS',             'PREMIUM',  900, 2200),
    ('PR_INFLUENCE',         'BUDGET_FRIENDLY', 200, 450),  ('PR_INFLUENCE',         'STANDARD', 450, 1000), ('PR_INFLUENCE',         'PREMIUM', 1000, 2500);
