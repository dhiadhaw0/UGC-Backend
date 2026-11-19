-- V3 : limite du nombre d'éléments de portfolio (paramètre métier modifiable par l'admin).
INSERT INTO platform_settings (key, value, description) VALUES
    ('portfolio_max_items', '30', 'Nombre maximum d''éléments dans le portfolio d''un créateur');
