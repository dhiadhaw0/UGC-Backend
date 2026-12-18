-- Politique de confidentialité : deux traitements ajoutés depuis sa première rédaction doivent y figurer.
--   1. le compte des marques qui consultent un profil créateur (accueil du créateur) ;
--   2. les témoignages publiés sur l'accueil public (nom, fonction, photo).
-- La section est AJOUTÉE à la fin du texte actuel (une modification faite par l'administrateur est conservée) et une
-- seule fois (marqueur dans le titre). Texte brut : « ## » = titre, ligne vide = nouveau paragraphe.
-- Comme les autres textes légaux, c'est un POINT DE DÉPART à faire relire par un juriste tunisien.
UPDATE content_pages
SET body = body || E'\n\n' || $$## 7. Consultations de profil et témoignages
Quand une marque ouvre le profil d'un créateur, la plateforme enregistre cette consultation : elle alimente la liste « récemment consultés » de la marque. Le créateur voit seulement le nombre de marques différentes qui ont consulté son profil au cours des 7 derniers jours, et seulement à partir de 3 marques. L'identité de ces marques ne lui est jamais communiquée.

Un témoignage affiché sur la page d'accueil montre le nom, la fonction et, si la personne l'a accepté, sa photo. Il n'est publié qu'avec son accord écrit. Vous pouvez demander à tout moment le retrait de votre témoignage depuis l'aide et le support : il est alors dépublié.$$,
    updated_at = now()
WHERE kind = 'LEGAL' AND slug = 'PRIVACY' AND language = 'fr' AND deleted_at IS NULL
  AND body NOT LIKE '%## 7. Consultations de profil et témoignages%';

UPDATE content_pages
SET body = body || E'\n\n' || $$## 7. Profile views and testimonials
When a brand opens a creator's profile, the platform records that view: it feeds the brand's "recently viewed" list. The creator only sees the number of different brands that viewed their profile over the last 7 days, and only from 3 brands onwards. The identity of those brands is never shared with them.

A testimonial shown on the home page displays the person's name, role and, if they agreed, their photo. It is only published with their written consent. You can ask at any time for your testimonial to be withdrawn from the help and support area: it is then unpublished.$$,
    updated_at = now()
WHERE kind = 'LEGAL' AND slug = 'PRIVACY' AND language = 'en' AND deleted_at IS NULL
  AND body NOT LIKE '%## 7. Profile views and testimonials%';
