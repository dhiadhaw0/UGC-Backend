-- Avis publics : le professionnel évalué peut répondre une fois à l'avis reçu (créateur ou marque).
ALTER TABLE reviews
    ADD COLUMN reply      TEXT,
    ADD COLUMN replied_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_reviews_reply CHECK (reply IS NULL OR
        (char_length(reply) BETWEEN 1 AND 1000 AND replied_at IS NOT NULL));
