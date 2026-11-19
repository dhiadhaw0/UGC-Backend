-- V11 : service IA (journal des prédictions) et analytics (insights de contenus), phase 8.
-- Ajouts par rapport à la spec : ai_prediction_logs (citée section 9) ; ugc_insights (groupe H, spec section 5)
-- avec created_at / updated_at / deleted_at comme toutes les tables ; paramètres ai_enabled et ugc_benchmark_cpm.

-- Une ligne par créateur noté par le service IA ou par la formule de repli : features, score, version du modèle.
CREATE TABLE ai_prediction_logs (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind          VARCHAR(20)   NOT NULL CHECK (kind IN ('SCORE', 'BRIEF')),
    source        VARCHAR(10)   NOT NULL CHECK (source IN ('AI', 'RULES')),
    model_version VARCHAR(100)  NOT NULL,
    campaign_id   UUID REFERENCES ugc_campaigns (id),
    creator_id    UUID REFERENCES creators (id),
    features      JSONB         NOT NULL,
    score         NUMERIC(5, 4) CHECK (score BETWEEN 0 AND 1),
    latency_ms    INT           CHECK (latency_ms >= 0),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_ai_prediction_logs_campaign ON ai_prediction_logs (campaign_id, created_at);
CREATE INDEX idx_ai_prediction_logs_created ON ai_prediction_logs (created_at);
-- les journaux sont un historique d'observation : jamais modifiés
CREATE TRIGGER trg_ai_prediction_logs_append_only
    BEFORE UPDATE ON ai_prediction_logs
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();

-- Instantanés des performances d'un contenu publié (le plus récent fait foi ; l'historique reste consultable).
CREATE TABLE ugc_insights (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_creator_id UUID          NOT NULL REFERENCES campaign_creators (id),
    post_url            VARCHAR(1000) NOT NULL,
    views               BIGINT        NOT NULL CHECK (views >= 0),
    likes               BIGINT        NOT NULL DEFAULT 0 CHECK (likes >= 0),
    comments            BIGINT        NOT NULL DEFAULT 0 CHECK (comments >= 0),
    shares              BIGINT        NOT NULL DEFAULT 0 CHECK (shares >= 0),
    saves               BIGINT        NOT NULL DEFAULT 0 CHECK (saves >= 0),
    engagement_rate     NUMERIC(7, 4) NOT NULL DEFAULT 0 CHECK (engagement_rate >= 0),
    source              VARCHAR(10)   NOT NULL CHECK (source IN ('API', 'MANUAL')),
    fetched_at          TIMESTAMPTZ   NOT NULL,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ
);
CREATE INDEX idx_ugc_insights_cc_fetched ON ugc_insights (campaign_creator_id, fetched_at);

INSERT INTO platform_settings (key, value, description) VALUES
    ('ai_enabled',        'false', 'Active le service IA (Brand Fit, brief) : « false » = formule à poids fixes et modèle de texte (activer après quelques centaines de paires observées)'),
    ('ugc_benchmark_cpm', '8',     'CPM de référence (EUR pour 1 000 vues) qui valorise les vues obtenues : sert au ROI estimé des campagnes UGC');
