-- Contenu public et administré : textes légaux, FAQ, ressources (blog) et pages par métier.
-- Lisible sans connexion (visiteurs) ; édité par l'admin, avec journal d'audit.
-- ATTENTION : les textes légaux fournis sont un POINT DE DÉPART à faire relire par un juriste tunisien
-- avant tout usage commercial (ce ne sont pas des conditions juridiquement validées).

CREATE TABLE content_pages (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind         VARCHAR(12)  NOT NULL CHECK (kind IN ('LEGAL', 'FAQ', 'ARTICLE', 'ROLE_PAGE')),
    slug         VARCHAR(80)  NOT NULL CHECK (slug ~ '^[A-Za-z0-9][A-Za-z0-9_-]*$'),
    language     VARCHAR(2)   NOT NULL CHECK (language IN ('fr', 'en', 'ar')),
    title        VARCHAR(200) NOT NULL,
    summary      VARCHAR(400),
    body         TEXT         NOT NULL CHECK (char_length(body) BETWEEN 1 AND 40000),
    category     VARCHAR(30),
    sort_order   INTEGER      NOT NULL DEFAULT 100 CHECK (sort_order BETWEEN 0 AND 100000),
    published    BOOLEAN      NOT NULL DEFAULT TRUE,
    published_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_content_pages_slug ON content_pages (kind, slug, language) WHERE deleted_at IS NULL;
CREATE INDEX idx_content_pages_kind ON content_pages (kind, language, sort_order) WHERE deleted_at IS NULL;

-- ------------------------------------------------------------------ textes légaux (point de départ)
INSERT INTO content_pages (kind, slug, language, title, summary, body, sort_order) VALUES
('LEGAL', 'TERMS', 'fr', 'Conditions générales d''utilisation', 'Les règles qui s''appliquent à l''usage de YouGC.',
$$## 1. Objet
YouGC met en relation des marques et des créatifs (photographes, vidéastes, créateurs de contenu, consultants…). La plateforme n'est pas partie aux contrats de prestation : elle fournit l'outil, le paiement en séquestre et l'accompagnement.

## 2. Comptes
Chaque personne crée un compte avec une adresse e-mail valide et un mot de passe personnel. Vous êtes responsable de l'activité de votre compte et des informations que vous fournissez.

## 3. Paiement en séquestre
Le montant d'une réservation est encaissé par la plateforme et conservé en séquestre. Il est libéré au créateur après l'approbation de la livraison par la marque, sous déduction de la commission affichée avant le paiement. En cas de litige, les fonds restent gelés jusqu'à la décision.

## 4. Contenus et droits
Le créateur reste titulaire de ses contenus. Les droits d'utilisation accordés à la marque sont ceux du contrat de cession signé dans le projet.

## 5. Comportements interdits
Contenus illicites, contournement du paiement, usurpation d'identité, harcèlement. Un contenu ou un compte peut être retiré après signalement.

## 6. Responsabilité
La plateforme s'efforce d'assurer la continuité du service sans la garantir. Elle n'est pas responsable de la qualité des prestations, que le séquestre et la procédure de litige permettent de contester.

## 7. Modification et contact
Ces conditions peuvent évoluer ; la date de mise à jour figure en haut de la page. Pour toute question, utilisez le centre d'aide.$$, 10),
('LEGAL', 'TERMS', 'en', 'Terms of use', 'The rules that apply when you use YouGC.',
$$## 1. Purpose
YouGC connects brands and creatives (photographers, videographers, content creators, consultants…). The platform is not a party to the service contracts: it provides the tool, escrow payment and support.

## 2. Accounts
Each person creates an account with a valid e-mail address and a personal password. You are responsible for your account's activity and for the information you provide.

## 3. Escrow payment
The amount of a booking is collected by the platform and held in escrow. It is released to the creator once the brand approves the delivery, minus the commission shown before payment. In a dispute, the funds stay frozen until a decision is made.

## 4. Content and rights
The creator remains the owner of their content. The usage rights granted to the brand are those of the rights agreement signed in the project.

## 5. Prohibited behaviour
Unlawful content, bypassing the payment, impersonation, harassment. Content or an account may be removed after a report.

## 6. Liability
The platform strives to keep the service running without guaranteeing it. It is not liable for the quality of the services, which escrow and the dispute procedure allow you to challenge.

## 7. Changes and contact
These terms may change; the update date is shown at the top of the page. For any question, use the help centre.$$, 10),
('LEGAL', 'PRIVACY', 'fr', 'Politique de confidentialité', 'Quelles données nous traitons, pourquoi, et comment les contrôler.',
$$## 1. Données collectées
Identité et coordonnées (nom, e-mail), profil professionnel, contenus que vous téléversez, messages échangés dans l'application, données de paiement traitées par notre prestataire de paiement (nous ne conservons pas votre numéro de carte) et données techniques de connexion.

## 2. Finalités
Fournir le service (réservations, paiement en séquestre, messagerie, livraison), sécuriser les comptes, prévenir la fraude, vous envoyer les notifications que vous avez activées et améliorer la plateforme.

## 3. Partage
Vos données ne sont partagées qu'avec les personnes concernées par vos projets, nos prestataires techniques (hébergement, paiement, envoi d'e-mails) et les autorités lorsque la loi l'exige. Nous ne vendons pas vos données.

## 4. Conservation
Les données sont conservées pendant la durée du compte, puis le temps nécessaire aux obligations légales et comptables.

## 5. Vos droits
Vous pouvez exporter vos données et demander la suppression de votre compte depuis les réglages de l'application. Vous pouvez aussi nous contacter via le centre d'aide.

## 6. Sécurité
Mots de passe chiffrés, connexions sécurisées, analyse antivirus des fichiers et journal d'audit des opérations sensibles.$$, 20),
('LEGAL', 'PRIVACY', 'en', 'Privacy policy', 'What data we process, why, and how you control it.',
$$## 1. Data we collect
Identity and contact details (name, e-mail), professional profile, content you upload, messages exchanged in the app, payment data handled by our payment provider (we do not store your card number) and technical sign-in data.

## 2. Purposes
Provide the service (bookings, escrow payment, messaging, delivery), secure accounts, prevent fraud, send you the notifications you enabled and improve the platform.

## 3. Sharing
Your data is shared only with the people involved in your projects, our technical providers (hosting, payment, e-mail delivery) and the authorities when the law requires it. We do not sell your data.

## 4. Retention
Data is kept for the life of the account, then for as long as legal and accounting obligations require.

## 5. Your rights
You can export your data and request the deletion of your account from the app settings. You can also contact us through the help centre.

## 6. Security
Encrypted passwords, secure connections, antivirus scanning of files and an audit log of sensitive operations.$$, 20);

-- ------------------------------------------------------------------ FAQ
INSERT INTO content_pages (kind, slug, language, title, body, category, sort_order) VALUES
('FAQ', 'how-escrow-works', 'fr', 'Comment fonctionne le paiement en séquestre ?', 'La marque paie la réservation à l''avance. L''argent est conservé par la plateforme et n''est libéré au créateur qu''après l''approbation de la livraison. En cas de désaccord, ouvrez un litige : les fonds restent gelés jusqu''à la décision.', 'PAYMENT', 10),
('FAQ', 'how-escrow-works', 'en', 'How does escrow payment work?', 'The brand pays the booking in advance. The money is held by the platform and released to the creator only after the delivery is approved. If you disagree, open a dispute: the funds stay frozen until a decision is made.', 'PAYMENT', 10),
('FAQ', 'commission', 'fr', 'Quelle est la commission de la plateforme ?', 'Le taux est affiché avant chaque paiement. Il est prélevé sur la part du créateur à la libération des fonds. Une formule d''abonnement peut réduire ce taux pour les marques.', 'PAYMENT', 20),
('FAQ', 'commission', 'en', 'What is the platform commission?', 'The rate is shown before each payment. It is deducted from the creator''s share when the funds are released. A subscription plan can lower this rate for brands.', 'PAYMENT', 20),
('FAQ', 'get-verified', 'fr', 'Comment faire valider mon profil de créateur ?', 'Complétez votre profil (métier, tarifs, portfolio). L''équipe vérifie ensuite votre profil ; vous êtes prévenu dès qu''il est validé. Seuls les profils validés apparaissent dans la recherche.', 'CREATORS', 10),
('FAQ', 'get-verified', 'en', 'How do I get my creator profile verified?', 'Complete your profile (role, rates, portfolio). The team then reviews it and you are notified once it is validated. Only validated profiles appear in search.', 'CREATORS', 10),
('FAQ', 'get-paid', 'fr', 'Comment suis-je payé en tant que créateur ?', 'Après l''approbation de votre livraison, votre part est virée sur votre compte de paiement ou créditée à votre portefeuille selon le mode choisi dans votre profil.', 'CREATORS', 20),
('FAQ', 'get-paid', 'en', 'How do I get paid as a creator?', 'After your delivery is approved, your share is transferred to your payout account or credited to your wallet, depending on the mode chosen in your profile.', 'CREATORS', 20),
('FAQ', 'book-a-creator', 'fr', 'Comment réserver un créateur ?', 'Décrivez votre projet dans un brief, choisissez une équipe proposée ou composez la vôtre, puis payez la réservation. Vous pouvez aussi publier une mission, commander un service au forfait ou demander un devis.', 'BRANDS', 10),
('FAQ', 'book-a-creator', 'en', 'How do I book a creator?', 'Describe your project in a brief, pick a suggested team or build your own, then pay the booking. You can also post a job, order a fixed-price service or request a quote.', 'BRANDS', 10),
('FAQ', 'revisions', 'fr', 'Que faire si la livraison ne convient pas ?', 'Demandez une révision avec un commentaire précis. Si le désaccord persiste, ouvrez un litige depuis la réservation : l''équipe examine les deux versions et décide.', 'BOOKINGS', 10),
('FAQ', 'revisions', 'en', 'What if the delivery is not satisfactory?', 'Request a revision with a precise comment. If the disagreement persists, open a dispute from the booking: the team reviews both sides and decides.', 'BOOKINGS', 10),
('FAQ', 'delete-account', 'fr', 'Comment supprimer mon compte ou exporter mes données ?', 'Depuis les réglages, section « Mes données » : l''export et la suppression sont disponibles. La suppression est refusée tant que des engagements sont en cours.', 'ACCOUNT', 10),
('FAQ', 'delete-account', 'en', 'How do I delete my account or export my data?', 'From the settings, "My data" section: export and deletion are available. Deletion is refused while commitments are in progress.', 'ACCOUNT', 10);

-- ------------------------------------------------------------------ ressources (blog)
INSERT INTO content_pages (kind, slug, language, title, summary, body, category, sort_order) VALUES
('ARTICLE', 'write-a-good-brief', 'fr', 'Rédiger un brief qui donne envie de répondre', 'Cinq éléments à préciser pour recevoir de meilleures propositions.',
$$## Pourquoi le brief compte
Un brief clair réduit les allers-retours et les révisions. Les créateurs répondent plus vite à ce qu'ils comprennent.

## Les cinq éléments
- L'objectif : à quoi servira le contenu ?
- Le public visé et le ton souhaité.
- Les livrables : formats, quantités, durées.
- Le calendrier : date de tournage et date de livraison.
- Le budget : une fourchette réaliste évite les mauvaises surprises.

## Un conseil
Ajoutez deux ou trois références visuelles : une image vaut mieux qu'un long paragraphe.$$, 'BRANDS', 10),
('ARTICLE', 'write-a-good-brief', 'en', 'Writing a brief people want to answer', 'Five things to specify to get better proposals.',
$$## Why the brief matters
A clear brief cuts back-and-forth and revisions. Creators reply faster to what they understand.

## The five elements
- The goal: what will the content be used for?
- The target audience and the tone you want.
- The deliverables: formats, quantities, durations.
- The schedule: shoot date and delivery date.
- The budget: a realistic range avoids bad surprises.

## One tip
Add two or three visual references: an image beats a long paragraph.$$, 'BRANDS', 10),
('ARTICLE', 'build-a-portfolio', 'fr', 'Construire un portfolio qui convainc les marques', 'Ce que les marques regardent en premier sur un profil de créateur.',
$$## Montrez votre meilleur travail
Quelques projets soignés valent mieux qu'une longue liste. Classez-les par type de prestation.

## Détaillez le contexte
Pour chaque étude de cas : le défi, votre solution, le résultat. Les marques cherchent des preuves, pas seulement des images.

## Gardez le profil à jour
Disponibilités, tarifs et délais habituels : un profil à jour reçoit plus de demandes.$$, 'CREATORS', 20),
('ARTICLE', 'build-a-portfolio', 'en', 'Building a portfolio that convinces brands', 'What brands look at first on a creator profile.',
$$## Show your best work
A few polished projects beat a long list. Sort them by type of service.

## Explain the context
For each case study: the challenge, your solution, the result. Brands look for proof, not just images.

## Keep your profile up to date
Availability, rates and usual turnaround: an up-to-date profile receives more requests.$$, 'CREATORS', 20);

-- ------------------------------------------------------------------ pages par métier (les métiers principaux)
INSERT INTO content_pages (kind, slug, language, title, summary, body, sort_order) VALUES
('ROLE_PAGE', 'PHOTOGRAPHER', 'fr', 'Photographes', 'Produit, portrait, lifestyle, événementiel.',
$$## Ce que fait un photographe sur YouGC
Il réalise les prises de vue d'une production : packshots, portraits, campagnes lifestyle, événements.

## Quand le réserver
Lancement de collection, catalogue e-commerce, contenu pour les réseaux sociaux, couverture d'un événement.

## Comment ça se passe
Décrivez votre projet, choisissez un photographe validé, payez en séquestre, recevez les fichiers et approuvez la livraison.$$, 10),
('ROLE_PAGE', 'PHOTOGRAPHER', 'en', 'Photographers', 'Product, portrait, lifestyle, events.',
$$## What a photographer does on YouGC
They handle the photo shoot of a production: packshots, portraits, lifestyle campaigns, events.

## When to book one
Collection launch, e-commerce catalogue, social media content, event coverage.

## How it works
Describe your project, choose a verified photographer, pay into escrow, receive the files and approve the delivery.$$, 10),
('ROLE_PAGE', 'VIDEOGRAPHER', 'fr', 'Vidéastes', 'Spots, reportages, contenus pour les réseaux.',
$$## Ce que fait un vidéaste sur YouGC
Il tourne et livre des vidéos : spots publicitaires, reportages, contenus verticaux pour les réseaux sociaux.

## Quand le réserver
Film de marque, teaser de lancement, tutoriels, vidéos produit.

## Comment ça se passe
Un brief, une équipe, un paiement en séquestre, des livraisons par étapes avec demande de révision si besoin.$$, 20),
('ROLE_PAGE', 'VIDEOGRAPHER', 'en', 'Videographers', 'Spots, reports, social media content.',
$$## What a videographer does on YouGC
They shoot and deliver videos: commercials, reports, vertical content for social media.

## When to book one
Brand film, launch teaser, tutorials, product videos.

## How it works
A brief, a team, escrow payment, staged deliveries with a revision request if needed.$$, 20),
('ROLE_PAGE', 'UGC_CREATOR', 'fr', 'Créateurs UGC', 'Contenus authentiques pour vos campagnes.',
$$## Ce que fait un créateur UGC sur YouGC
Il tourne des contenus authentiques, à la manière d'un client, que la marque diffuse sur ses propres comptes ou en publicité.

## Quand le réserver
Campagne de 10 à 120 créateurs, lancement produit, preuve sociale.

## Comment ça se passe
Choisissez la taille de campagne, laissez la plateforme présélectionner, envoyez les offres et validez chaque contenu.$$, 30),
('ROLE_PAGE', 'UGC_CREATOR', 'en', 'UGC creators', 'Authentic content for your campaigns.',
$$## What a UGC creator does on YouGC
They shoot authentic, customer-style content that the brand publishes on its own accounts or in ads.

## When to book one
Campaigns of 10 to 120 creators, product launches, social proof.

## How it works
Choose the campaign size, let the platform shortlist, send offers and approve each piece of content.$$, 30),
('ROLE_PAGE', 'COMMUNITY_MANAGER', 'fr', 'Community managers', 'Animation et modération de vos communautés.',
$$## Ce que fait un community manager sur YouGC
Il anime vos réseaux sociaux : calendrier éditorial, publications, réponses aux commentaires, reporting.

## Quand le réserver
Lancement d'une marque, besoin d'un rythme de publication régulier, gestion d'une communauté active.

## Comment ça se passe
Publiez une mission, comparez les candidatures, ou demandez un devis directement à un profil.$$, 40),
('ROLE_PAGE', 'COMMUNITY_MANAGER', 'en', 'Community managers', 'Running and moderating your communities.',
$$## What a community manager does on YouGC
They run your social networks: editorial calendar, posts, replies to comments, reporting.

## When to book one
Brand launch, need for a regular publishing rhythm, managing an active community.

## How it works
Post a job and compare applications, or request a quote directly from a profile.$$, 40),
('ROLE_PAGE', 'GRAPHIC_DESIGNER', 'fr', 'Graphistes', 'Identité visuelle, supports, visuels de campagne.',
$$## Ce que fait un graphiste sur YouGC
Il conçoit vos visuels : logo, charte, supports imprimés, bannières et visuels de campagne.

## Quand le réserver
Création ou refonte d'identité, supports pour un événement, déclinaisons pour les réseaux.

## Comment ça se passe
Commandez un service au forfait avec son prix et son délai, ou demandez un devis sur mesure.$$, 50),
('ROLE_PAGE', 'GRAPHIC_DESIGNER', 'en', 'Graphic designers', 'Visual identity, collateral, campaign visuals.',
$$## What a graphic designer does on YouGC
They design your visuals: logo, brand guidelines, printed collateral, banners and campaign visuals.

## When to book one
Creating or refreshing an identity, collateral for an event, variations for social media.

## How it works
Order a fixed-price service with its price and lead time, or request a custom quote.$$, 50);
