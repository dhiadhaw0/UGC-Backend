-- Position d'un commentaire de fichier : page d'un PDF, ou point d'une image (millièmes de la largeur et de la hauteur).
-- Au plus un seul genre de position par commentaire (seconde d'une vidéo OU page OU point).
ALTER TABLE project_file_comments
    ADD COLUMN page_number INTEGER CHECK (page_number IS NULL OR page_number BETWEEN 1 AND 10000),
    ADD COLUMN pin_x       INTEGER CHECK (pin_x IS NULL OR pin_x BETWEEN 0 AND 1000),
    ADD COLUMN pin_y       INTEGER CHECK (pin_y IS NULL OR pin_y BETWEEN 0 AND 1000),
    ADD CONSTRAINT chk_comment_pin_pair CHECK ((pin_x IS NULL) = (pin_y IS NULL)),
    ADD CONSTRAINT chk_comment_one_position CHECK (
        (CASE WHEN timecode_ms IS NULL THEN 0 ELSE 1 END)
        + (CASE WHEN page_number IS NULL THEN 0 ELSE 1 END)
        + (CASE WHEN pin_x IS NULL THEN 0 ELSE 1 END) <= 1);
