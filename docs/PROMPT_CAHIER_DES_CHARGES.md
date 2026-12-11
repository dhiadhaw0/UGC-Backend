# Prompt — Rédaction du cahier des charges YouGC

> À copier-coller tel quel dans une nouvelle conversation Claude. Il est autonome : l'agent qui le reçoit n'a pas besoin d'accéder au code.
> Remplir les champs entre crochets de la section 0 avant l'envoi (ou laisser l'agent poser les questions).

---

## 0. Ta mission et le contexte de la demande

Tu es un **analyste fonctionnel / chef de projet senior** (marketplaces, paiement, produits mobiles). Tu dois rédiger le **cahier des charges** complet de la plateforme **YouGC**, en **français**, à partir de la description de projet ci-dessous. Cette description a été extraite du dépôt réel du projet (spécification, schéma de base, API publiée, runbook, liste des décisions ouvertes) : **elle fait foi**.

Informations de cadrage (à compléter par le demandeur) :
- Destinataires du cahier des charges : **client / prestataire** (document contractuel : il doit permettre de faire développer, chiffrer et recevoir ce qui reste à construire).
- Objectif du document : cadrer le développement restant (applications Flutter, back-office web, vérification des services externes, mise en production) en s'appuyant sur le backend existant, présenté comme socle déjà livré.
- Périmètre à couvrir : tout le produit : backend existant + applications Flutter + back-office + mise en production.
- Niveau de détail souhaité : **standard (40–60 pages)**.
- **Marché de lancement (V1) : la Tunisie, devise : dinar tunisien (TND).** C'est une contrainte structurante, voir l'encadré ci-dessous.
- Hébergement cible : **non choisi** (décision ouverte ❓ : comparer Railway, Render, Fly.io, AWS, en tenant compte de la latence vers la Tunisie et de l'hébergement des données personnelles).
- Budget / chiffrage, date de lancement, équipe de réalisation (interne, prestataire, mixte, effectifs), rôles côté client (chef de produit, recette) : **non précisés**. Ne pas inventer : fournir une structure de chiffrage vide, un ordre de grandeur clairement étiqueté, et lister ces points dans l'annexe « Points à valider ».
- Format de sortie : **un fichier Markdown structuré avec diagrammes Mermaid**, prêt à être converti en PDF (la conversion en PDF sera faite ensuite, ne rends pas le PDF toi-même).

> **⚠️ Contrainte structurante : marché tunisien et TND.** Le backend existant est conçu et testé pour **l'euro uniquement** (colonne `currency` à `EUR` par défaut, montants `NUMERIC(12,2)`, grille de tarifs et budgets S/M/L exprimés en euros) et son **séquestre repose entièrement sur Stripe Connect** (comptes créateurs KYC, PaymentIntent, transferts, webhooks). À la connaissance de l'auteur de ce prompt (**non vérifiée dans le dépôt, à contrôler auprès de Stripe**), Stripe ne permet pas d'ouvrir un compte marchand ni des comptes connectés en Tunisie et ne gère pas le TND comme devise de paiement. Le cahier des charges doit donc traiter, dans une section dédiée et dans les risques, un **chantier « paiement local »** : choix d'un prestataire de paiement acceptant le TND et les cartes tunisiennes (pistes à évaluer, sans rien affirmer : Konnect, Flouci, Paymee, passerelles bancaires type ClicToPay/SMT, ou structure à l'étranger), faisabilité du **séquestre et du versement aux créateurs** avec ce prestataire (sinon, séquestre « maison » sur compte bancaire et virements manuels, avec ses implications juridiques et de conformité), remplacement de la passerelle `StripeGateway` derrière une interface, **TND à 3 décimales** (millimes : le type `NUMERIC(12,2)` et les règles d'arrondi sont à revoir), conversion des grilles de tarifs et budgets en TND, TVA et facturation tunisiennes (non traitées), contrôle des changes si des marques ou créateurs sont à l'étranger, et **cadre légal des données personnelles tunisien** (loi organique n° 2004-63, autorité INPDP) en plus du RGPD si des résidents européens sont concernés. Chiffre l'impact sur les exigences de paiement (FR et NFR) et signale tout ce qui, dans la description ci-dessous, suppose Stripe ou l'euro.

**Avant de rédiger**, si une de ces informations manque (notamment budget, date de lancement et équipe), pose-moi au plus 6 questions groupées en une seule fois, puis rédige. **Ne jamais inventer** un chiffre, un tarif, une échéance, un nom de société ou une règle juridique absents de ce prompt : écris `[À CONFIRMER]` et liste-les dans une annexe « Points à valider ». Distingue toujours clairement : **✅ réalisé et testé**, **⚠️ réalisé mais jamais vérifié contre le service réel**, **❌ non réalisé**, **❓ décision à prendre**.

---

## 1. Présentation du produit

**YouGC** est une **marketplace qui met en relation directe des marques et des créatifs** (photographes, vidéastes, créateurs UGC…), **sans agence**. Deux produits partagent le même socle :

| | Production structurée | Campagne UGC |
|---|---|---|
| Taille | équipe de 2 à 8 personnes | 3 à 120 créateurs en parallèle |
| Réservation | BUILD (la marque compose son équipe), SUGGEST (3 équipes suggérées, une par palier de budget), CURATED (proposition rédigée par un admin, avec moodboard) | automatisée : shortlist, offres en masse, remplacement automatique des refus |
| Brief | 5 questions (objectif, style, lieu, timeline, budget) | assistant en 7 étapes (objectif, produit, audience, formats, budget, ton, calendrier) + brief rédigé par IA |
| Priorité | qualité artistique | performance, volume, ROI |
| Livraison | photos/vidéos approuvées en bloc | par créateur : DRAFT → révision(s) → FINAL (+ RAW) |
| Mesure | satisfaction de la marque | vues, engagement, CPM, ROI |

**Valeur ajoutée** : réservation guidée, **paiement sécurisé par séquestre (escrow)** libéré à l'approbation des livrables, chat intégré, livraison de fichiers contrôlée par antivirus, et **couche IA** (score d'adéquation marque/créateur « Brand Fit », génération de brief, prévision de vues, optimisation de shortlist).

**Acteurs** :
- **Marque (BRAND)** : crée un brief ou une campagne, choisit équipe/shortlist, paie, valide les livrables, consulte les résultats.
- **Créateur (CREATOR)** : publie profil, portfolio, tarifs et disponibilités, accepte les invitations/offres, livre, est payé (compte Stripe Connect obligatoire).
- **Administrateur (ADMIN)** : valide les créateurs, gère catalogue et tarifs, arbitre les litiges, modère, suit paiements et qualité, consulte le journal d'audit.

**Hors périmètre initial** : application d'édition vidéo, marketplace de studios avec calendrier temps réel, paiement par abonnement, facturation fiscale/TVA.

---

## 2. Parcours et règles métier clés

### 2.1 Production structurée (de bout en bout)
1. La marque remplit un **brief** (brouillon sauvegardé par étape → soumission). Validations : dates cohérentes, budget compatible avec le type de production.
2. Le **matching par règles** (rôle requis, créateur disponible, palier, tarif dans le budget, tri par note puis proximité) produit **3 équipes** (une par palier) ou, pour une campagne S/M/L, 2 à 3 propositions avec moodboard et livrables. Mode BUILD : recherche filtrée + panier d'équipe avec total en direct.
3. La marque choisit : création d'une **réservation** (statut PENDING) et d'une **invitation par membre**. Chaque créateur accepte ou refuse dans un **délai de 48 h** ; un refus ou une expiration déclenche la recherche d'un remplaçant (même rôle, même palier).
4. **Quand tous les membres ont accepté**, la marque paie (Stripe, `PaymentIntent`). Les fonds sont **bloqués (ESCROWED)**, la réservation passe CONFIRMED, **le chat de groupe s'ouvre**. (Décision prise : le paiement vient après l'acceptation de tous, pour éviter des remboursements si un créateur refuse.)
5. Les créateurs **livrent** (upload direct par URL pré-signée, contrôle taille/type, analyse antivirus). La marque **approuve** ou **demande une révision** (plafond : **2 révisions** par livrable). Sans réponse pendant **7 jours** : **approbation automatique** et libération des fonds.
6. À chaque approbation, le séquestre est **libéré par créateur** (transfert Stripe Connect), la **commission plateforme (15 %, à décider)** est retenue. Quand tout est libéré : réservation COMPLETED, **avis croisés**, recalcul des scores de fiabilité.
7. **Annulation** avant paiement : sans frais. Après paiement : remboursement selon une règle à définir avec un avocat (frais de traitement paramétrable, 0 % par défaut). **Litige** : réservation DISPUTED, fonds gelés, l'admin tranche (BRAND / CREATOR / SPLIT en pourcentage) ; tout est tracé dans le journal d'audit.

### 2.2 Campagne UGC (3 à 120 créateurs)
1. **Assistant en 7 étapes** avec estimation automatique (nombre de créateurs, budget, reach estimé) ; **brief généré par IA** (éditable) ; statut SETUP.
2. **Shortlist** classée par Brand Fit (IA, ou formule de repli) avec la source du score affichée ; confirmation manuelle ou automatique.
3. **Offres en masse** envoyées par tâche asynchrone (**50 par minute**, aucune en double) ; accepter/refuser ; **remplacement automatique** d'un refus ou d'une expiration (prochain créateur au Brand Fit proche, dans la limite du budget restant).
4. **Dépôt unique** de la marque à l'activation ; **un séquestre par créateur** accepté ; libération à l'approbation du contenu FINAL.
5. **Logistique** : adresse du créateur **chiffrée** (visible seulement du créateur et des personnes autorisées), expédition, numéro de suivi, confirmation de réception ; **le délai de livraison court à partir de la réception**.
6. **Livraison** par créateur (DRAFT → révision → FINAL, RAW visible de la marque seulement après paiement libéré), échéances et rappels (48 h et 24 h avant).
7. **Analytics** : vues, likes, commentaires, partages, saves par contenu ; taux d'engagement, CPM, ROI (formule de ROI **à confirmer par le métier** : basée sur un CPM de référence paramétrable) ; classement des créateurs ; **rapport PDF et CSV**. Collecte **manuelle** ou **automatique** (YouTube, TikTok, Instagram) une fois l'adresse de la publication saisie.
8. **Litige de campagne** : seule la part d'**un** créateur est gelée, les autres continuent. **Retrait d'un créateur** après activation : remboursement **total, sans frais, commission comprise** (choix du propriétaire), frais Stripe à la charge de la plateforme.
9. **Annulation de campagne** avant COMPLETED : offres retirées, dépôt remboursé.

### 2.3 Paramètres métier (modifiables par l'admin sans déploiement, table `platform_settings`)
| Paramètre | Valeur par défaut |
|---|---|
| Délai d'acceptation d'une invitation | 48 h |
| Révisions incluses par livrable | 2 |
| Approbation automatique | 7 jours |
| Commission de la plateforme | 15 % (à décider) |
| Frais de traitement à l'annulation | 0 % (règle juridique à définir) |
| Rappels de deadline | 48 h et 24 h avant |
| Verrouillage de compte | 5 échecs consécutifs → 15 min |
| Cadence des offres en masse | 50 / minute |
| Conservation : jetons 30 j, historique de connexion 365 j, notifications 180 j, appareils push 180 j, clés d'idempotence 30 j, journal IA 730 j, événements Stripe 90 j | **durées à valider par un juriste** |
| Interrupteur IA (`ai_enabled`) | réglable par l'admin |

### 2.4 Machines à états (toute transition interdite est refusée, chaque transition est historisée)
- **Réservation** : PENDING → CONFIRMED → IN_PROGRESS → DELIVERED → COMPLETED ; CANCELLED (depuis PENDING/CONFIRMED) ; DISPUTED (depuis IN_PROGRESS/DELIVERED).
- **Membre** : INVITED → ACCEPTED / DECLINED / EXPIRED.
- **Paiement** : PENDING → ESCROWED → (PARTIALLY_RELEASED) → RELEASED ; ESCROWED/PARTIALLY_RELEASED → REFUNDED ; PENDING → FAILED. Part par créateur : PENDING → RELEASED / REFUNDED.
- **Livraison** : PENDING → UPLOADED → UNDER_REVIEW → APPROVED, ou REVISION_REQUESTED → UPLOADED (boucle plafonnée).
- **Brief** : DRAFT → SUBMITTED → MATCHED → BOOKED / CANCELLED. **Proposition** : PENDING → ACCEPTED / REJECTED.
- **Campagne UGC** : SETUP → MATCHING → ACTIVE → REVIEWING → COMPLETED ; CANCELLED avant COMPLETED.
- **Créateur de campagne** : PENDING → ACCEPTED → DELIVERED → PAID ; PENDING → DECLINED / REPLACED ; ACCEPTED → REMOVED (retrait avec remboursement).
- **Contenu UGC** : PENDING → REVISION → APPROVED. **Expédition** : TO_SHIP → SHIPPED → DELIVERED → RECEIVED (ou LOST).
- **Litige** : OPEN → UNDER_REVIEW → RESOLVED_BRAND / RESOLVED_CREATOR / SPLIT. **Vérification créateur** : PENDING → VERIFIED / REJECTED.
- **Fichier** : PENDING → CLEAN / INFECTED / ERROR (seul un fichier CLEAN est servi ou validable).

---

## 3. Fonctionnalités par module (16 modules fonctionnels)

| Module | Contenu |
|---|---|
| M01 Auth | Inscription marque/créateur, vérification d'e-mail obligatoire pour se connecter, connexion/déconnexion, JWT d'accès 15 min + refresh à rotation et révocation, mot de passe oublié, verrouillage après échecs, journal des connexions, rôles BRAND/CREATOR/ADMIN, contrôle d'accès par **rôle ET propriétaire**. OAuth Google/Apple : prévu (phase ultérieure, non réalisé). |
| M02 Profils | Marque (entreprise, secteur, site, logo, cible d'audience, budget par défaut). Créateur (rôle principal + secondaires, bio, localisation, palier, tarifs min/max, expérience, disponibilité), portfolio photo/vidéo, calendrier de disponibilité, validation admin, recherche filtrée paginée (rôle, pays, palier, tarif, note, disponibilité). |
| M03 Catalogue | 6 catégories, **14 types de production**, 3 niveaux de complexité, modes de réservation autorisés par type, rôles par défaut. Lecture seule pour les utilisateurs, administrable. |
| M04 Budget | 3 paliers (BUDGET_FRIENDLY, STANDARD, PREMIUM), fourchettes de tarifs par rôle et palier, estimation du coût d'une équipe, contrôle de cohérence d'un tarif créateur. |
| M05 Brief | Smart Brief 5 questions, brouillon, soumission, validations métier. |
| M06 Matching | SUGGEST (3 propositions), BUILD (recherche + panier), CURATED (admin) ; règles d'abord, IA ensuite avec repli. |
| M07 Campagnes S/M/L | S : 1 000–2 500 € · M : 3 500–8 000 € · L : 10 000–25 000 €, avec rôles et livrables prédéfinis ; 2 à 3 propositions avec moodboard. |
| M08 Réservation | Création depuis proposition ou panier, invitations, remplacement, expiration, annulation, historique. |
| M09 Chat | Conversation de groupe par réservation **et par campagne UGC** ; texte, fichiers (analysés par antivirus), messages système ; WebSocket STOMP + Redis ; accusés de lecture ; historique paginé ; push hors ligne ; **signalement et masquage de messages**. |
| M10 Paiement | Stripe Connect (mode test) : onboarding KYC du créateur, PaymentIntent, webhooks signés et idempotents, séquestre, libération par créateur, commission, remboursements total/partiel, **grand livre append-only (somme des écritures = 0, contrôlée chaque jour)**. |
| M11 Livraison | Upload par URL pré-signée (images ≤ 15 Mo ; vidéos ≤ 500 Mo ; JPEG/PNG/WebP/GIF, MP4/MOV/WebM, MP3/WAV/M4A, PDF), antivirus, revue, révisions plafonnées, approbation automatique. |
| M12 UGC | Voir 2.2 ; profils UGC enrichis (tiers NANO, MICRO, MID, MACRO, CELEB déduits de l'audience ; vues moyennes, engagement, fréquence, audience, scores de performance et de fiabilité, taux d'acceptation, délai de livraison, prix par vidéo, accepte cadeau/payant) ; taxonomie (catégories, sous-catégories, tags STYLE/TONE/FORMAT/PERSONALITY). |
| M13 Analytics | Insights, engagement, CPM, ROI, classement, rapport PDF/CSV, collecte automatique via connexions aux réseaux sociaux (jetons chiffrés, expiration signalée). |
| M14 Logistique | Adresse chiffrée, transporteur, suivi, réception. |
| M15 Notifications | In-app, e-mail, push FCM ; préférences par canal et par type ; modèles FR/EN ; liens profonds. |
| M16 Admin | Validation des créateurs, briefs/équipes curées, catalogue et grille de tarifs, paramètres, paiements, litiges (réservation et campagne), retrait d'un créateur avec remboursement, **modération** (file de signalements), **gestion des fichiers/antivirus**, tableau de bord, journal d'audit. |

**Ajouts au-delà de la spec d'origine (déjà réalisés)** : antivirus ClamAV asynchrone sur tous les fichiers, modération par signalement, chat de campagne, litiges de campagne par part de créateur, retrait d'un créateur avec remboursement, journal IA étendu, connexions aux réseaux sociaux et relevé automatique des statistiques, export et effacement RGPD, limitation de débit, révocation immédiate des jetons d'un compte supprimé.

---

## 4. Données et référentiels

- **~55 tables PostgreSQL en 9 groupes** : A identité/profils · B référentiel · C brief/matching · D réservation · E chat · F paiement/séquestre/grand livre · G livraison · H UGC multi-créateurs · I transverse (notifications, avis, litiges, audit, journal IA, fichiers, signalements, connexions sociales). 17 migrations Flyway.
- **Conventions** : clé UUID ; `created_at`/`updated_at` ; **suppression logique** (`deleted_at`, jamais physique) ; verrouillage optimiste (`version`) sur les tables financières et de réservation ; montants `NUMERIC(12,2)` + devise (EUR) ; énumérations contraintes ; audiences en JSONB ; **toute clé étrangère est indexée**.
- **11 rôles créatifs** : PHOTOGRAPHER, VIDEOGRAPHER, MODEL, MUA, STYLIST, DA, AUDIO, EDITOR, PRODUCER, UGC_CREATOR, STUDIO.
- **14 types de production** : Portrait/Headshot, Fashion Lookbook, Product Photoshoot, Editorial Campaign Shoot (photo) · Social Reel, Brand Film, Music Video (vidéo) · Podcast Episode, Video Interview (podcast/interview) · UGC Video, UGC Photo Pack (UGC) · Event Coverage (événement) · Campaign Production, Multi-channel Campaign (campagne, réservées aux modes SUGGEST/CURATED).
- **Fourchettes de tarifs de départ (€ **par mission**, min–max ; modifiables par l'admin)** par palier Budget / Standard / Premium : Photographe 150–350 / 350–700 / 700–1500 · Vidéaste 200–400 / 400–900 / 900–2000 · Modèle 80–200 / 200–500 / 500–1500 · MUA 80–150 / 150–300 / 300–600 · Styliste 100–200 / 200–400 / 400–900 · DA 150–300 / 300–600 / 600–1200 · Audio 100–250 / 250–500 / 500–1000 · Monteur 100–250 / 250–500 / 500–1100 · Producteur 200–400 / 400–800 / 800–1800 · Créateur UGC 50–150 / 150–400 / 400–1000 · Studio 150–300 / 300–700 / 700–1500.

---

## 5. Service IA

Application **FastAPI (Python 3.12)** séparée, appelée **uniquement** par le backend (jeton partagé). Quatre fonctions : (1) **Brand Fit** `POST /v1/score` (0–1, 6 composantes, jusqu'à 200 créateurs ; formule `0,35·Catégorie + 0,25·Style + 0,15·Audience + 0,15·Performance + 0,05·Fiabilité + 0,05·Historique`, remplacée par un modèle LightGBM quand les artefacts existent) ; (2) **génération de brief** via l'API Claude, sortie JSON validée par schéma ; (3) **prévision de vues** (`VuesMoy × MultCatégorie × Tendance × IndiceFiabilité`, intervalle ±25 %) ; (4) **optimisation de shortlist** sous contraintes (OR-Tools : budget, reach cible, plafond par tier). Fiabilité = 100 − 10 × retards − 5 × refus.

**Robustesse** : timeout 2 s, 2 essais, disjoncteur ; si l'IA est indisponible ou désactivée, le backend **bascule sans erreur visible** sur la formule Java (identique à 4 décimales, vérifié par test de contrat) et marque la proposition « règles ». Chaque appel est journalisé (`ai_prediction_logs`), les scores sont mis en cache 1 h. **Limite connue** : le modèle appris n'est **pas livré** (il faut des campagnes réelles ; données synthétiques sinon) → démarrage en mode formule, activation de l'IA après quelques centaines de paires observées, réentraînement mensuel prévu.

---

## 6. Exigences non fonctionnelles

- **Sécurité** : mots de passe hachés, JWT signé (clé en variable d'environnement), accès par rôle **et** propriétaire (un 404 est renvoyé pour la ressource d'autrui), validation de toutes les entrées, erreurs normalisées RFC 7807 avec code stable, limitation de débit (connexion 10/min/IP ; inscription et récupération 5/10 min/IP ; API 300/min), en-têtes HSTS/CSP, CORS restreint, aucune donnée de carte côté backend, signature des webhooks Stripe, données sensibles chiffrées AES-256-GCM, aucun secret dans le dépôt, URLs de fichiers pré-signées et courtes, **antivirus fail-closed** (un fichier non sain n'est jamais servi ni validé, donc ne libère jamais d'argent).
- **Conformité données personnelles** (marché tunisien : loi organique 2004-63 et INPDP, à faire confirmer par un juriste local ; RGPD applicable en plus si des résidents de l'UE sont concernés). Mesures déjà en place, conçues pour le RGPD : export des données (`GET /me/export`), effacement par anonymisation (`POST /me/erasure`, mot de passe requis, refusé tant qu'un engagement est ouvert) en conservant paiements/grand livre/audit sans identité, durées de conservation automatiques et paramétrables, adresses chiffrées, journaux sans donnée personnelle. **À fournir par un juriste** : CGU, mentions légales, politique de confidentialité, base légale par traitement, registre des traitements, durées définitives, **contrat type marque/créateur (cession de droits)**, règle d'annulation/remboursement, contestation d'un score IA.
- **Performance** : < 300 ms pour 95 % des requêtes simples ; < 2 s pour classer 200 créateurs ; pas de requêtes N+1 (testé) ; pagination partout ; campagne de 120 créateurs supportée.
- **Disponibilité et résilience** : appels externes avec timeout/retry/disjoncteur (Resilience4j) ; Redis indisponible → limitation de débit « fail-open » ; plusieurs instances possibles (tâches planifiées verrouillées) ; arrêt gracieux ; sauvegarde PostgreSQL quotidienne et test de restauration trimestriel.
- **Observabilité** : logs JSON avec identifiant de corrélation, métriques Prometheus (paiements, webhooks Stripe, grand livre déséquilibré, IA, rejets de limitation), alertes (`ops/prometheus-alerts.yml`), runbook d'exploitation. Grafana et Sentry sont **prévus mais non installés**.
- **Qualité** : 283 tests unitaires + 458 tests d'intégration (Testcontainers PostgreSQL/Redis/MinIO/ClamAV, WireMock pour Stripe/IA/FCM/réseaux sociaux) + tests du service IA (pytest) + tests d'architecture et d'audit (couches, contrôle d'accès de chaque route, index sur chaque clé étrangère, N+1, documentation des variables d'environnement, verrouillage des tâches planifiées, schéma OpenAPI à jour).
- **Accessibilité / i18n (applications)** : français par défaut + anglais, thème clair/sombre, contraste AA, cibles ≥ 48 dp.

---

## 7. Architecture et environnement technique

- **Backend** : monolithe modulaire **Java 21 / Spring Boot 3.5 / Maven**, package `com.yougc`, organisation **en couches par type technique** (controller → service → repository → entity ; DTO en `record` + MapStruct ; Lombok interdit ; injection par constructeur ; horloge injectée) — choix du propriétaire.
- **Données** : PostgreSQL 16 + Flyway ; Redis (limitation de débit, cache des scores, relais du chat, révocation de jetons) ; stockage S3 compatible (MinIO en local, bucket géré en production).
- **API** : REST `/api/v1` (**126 opérations**, 108 chemins, OpenAPI publié + collection Postman) + WebSocket STOMP `/ws` ; pagination `?page=&size=&sort=` ; `Idempotency-Key` obligatoire sur création de réservation, paiements et remboursements.
- **Services externes** : Stripe Connect (paiement, KYC, transferts) · Firebase Cloud Messaging (push) · SMTP/SendGrid/Postmark (e-mail ; MailHog en local) · API YouTube Data, TikTok, Instagram (statistiques) · API Claude (brief) · ClamAV (antivirus) · service IA FastAPI.
- **Intégration continue** : workflow GitHub Actions (`ci.yml`) à chaque push sur `main` et chaque pull request : `./mvnw verify` (tests unitaires + intégration avec Testcontainers) et tests pytest du service IA, rapports de tests conservés.
- **Exploitation** : Docker multi-étapes, `docker-compose.prod.yml` (Caddy avec TLS automatique → backend → PostgreSQL + Redis en réseau interne), 3 profils (`local`, `test`, `prod` sans aucune valeur par défaut), 3 environnements (local, staging avec Stripe test, production), premier administrateur créé par variables d'environnement.
- **Clients (à construire)** : 2 applications **Flutter** (YouGC Marque, YouGC Créateur, iOS + Android) + **back-office web** (Flutter web), monorepo `melos`, Riverpod, go_router, client Dart **généré depuis OpenAPI**, Stripe Payment Sheet, `firebase_messaging`, client STOMP, stockage sécurisé des jetons. **Aucune logique d'argent côté application** : elle affiche l'état renvoyé par le serveur.

### Écrans à spécifier
- **App Marque** : inscription/vérification/onboarding ; découverte et fiche créateur ; brief de production (assistant) et choix d'équipe ; réservations (membres, historique, annulation, paiement, livraisons, révisions, litige, avis) ; campagnes UGC (assistant 7 étapes, estimation, brief IA, shortlist avec source du score, offres, dépôt, tableau de bord, relecture des contenus, logistique, insights et rapport, litige de part, annulation) ; chat ; notifications et préférences ; export et suppression de compte.
- **App Créateur** : inscription ; profil et portfolio ; disponibilités ; compte de paiement Stripe ; profil UGC ; invitations et offres avec compte à rebours ; dépôt des livrables avec statut d'analyse ; expédition (saisie de l'adresse) ; saisie de statistiques et connexion TikTok/Instagram ; paiements reçus ; litiges ; avis ; chat ; notifications ; export/suppression.
- **Back-office** : tableau de bord ; validation des créateurs ; briefs et équipes curées ; paiements/séquestre ; litiges (décision BRAND/CREATOR/SPLIT %) ; retrait d'un créateur avec remboursement (confirmation en deux étapes) ; modération ; fichiers/antivirus ; paramètres et tarifs ; journal d'audit ; export CSV.

---

## 8. État d'avancement (à reporter fidèlement dans le cahier des charges)

**✅ Réalisé et testé** : fondations, auth et profils, catalogue/budget/brief, matching et campagnes S/M/L, réservation et chat, paiement et séquestre (grand livre), livraison/notifications/avis/litiges/admin, campagnes UGC multi-créateurs et logistique, service IA et analytics, durcissement (RGPD, observabilité, Docker de production), complétude (antivirus, modération, chat et litiges de campagne, FCM, relevé des statistiques, journal IA). **Le backend est terminé.** Livrés : schéma OpenAPI, collection Postman, runbook, prompt de construction des applications Flutter.

**⚠️ Réalisé mais JAMAIS vérifié contre le vrai service** (testé uniquement contre des simulateurs) : **Stripe Connect** (un tour complet en mode test est obligatoire avant la production), **push FCM** (projet Firebase à créer), **API TikTok / Instagram / YouTube** (revue d'application Meta/TikTok, clés, portées et noms de champs à confirmer), modèle IA appris (absent : le service répond par la formule).

**❌ Non réalisé** : applications Flutter (Marque, Créateur) et back-office web ; modèle IA appris ; collecte automatique de la **première** publication d'un créateur ; rafraîchissement des jetons TikTok/Instagram ; modération automatique du texte et des images ; contestation d'un score IA ; remboursement partiel libre d'un créateur hors litige (le partage passe par un litige SPLIT) ; facturation et TVA ; OAuth Google/Apple ; SpotBugs/Checkstyle ; **déploiement automatique** (l'intégration continue GitHub Actions existe : build, tests Java, tests du service IA ; mais ni construction/publication d'image Docker, ni déploiement en staging ou production) ; **tableaux de bord Grafana et suivi d'erreurs Sentry** (seules les métriques Prometheus et les alertes sont en place) ; **tests de charge** k6/Gatling (seuls des tests de latence et d'absence de N+1 existent, dans `PerformanceIT`).

**❓ Décisions à prendre** : taux de commission définitif (15 % proposé) ; formule du ROI ; règle d'annulation et frais de traitement ; visibilité des fichiers RAW (après paiement libéré — à confirmer) ; durées de conservation RGPD ; accès de Prometheus aux métriques (port de gestion interne ou jeton de service) ; révocation générale des jetons d'accès (aujourd'hui seulement à la suppression de compte) ; hébergement cible (Railway, Render, Fly.io ou AWS) ; **prestataire de paiement pour la Tunisie et passage au TND (Stripe Connect et l'euro sont codés en dur dans le séquestre actuel)** ; lecture publique des médias de portfolio ; modération automatique ; politique de contestation des scores ; marchés et devises (décidé : Tunisie et TND ; EUR seul dans le code aujourd'hui).

---

## 9. Livrable attendu

Rédige le cahier des charges avec **ce plan** (adapte les titres si le cadrage de la section 0 l'exige) :

1. **Synthèse de direction** (1 page) : problème, solution, valeur, périmètre, état d'avancement, décisions clés.
2. **Contexte et objectifs** : vision, enjeux, objectifs mesurables (indicateurs de succès à proposer, marqués `[À CONFIRMER]`), cibles et personas (marque, créateur, admin).
3. **Périmètre** : inclus / exclus / évolutions futures (MVP, UGC, IA, applications).
4. **Parcours utilisateurs** : un récit par acteur et par produit, avec schémas de séquence (Mermaid) pour l'escrow, l'invitation/remplacement, la livraison/révision, le litige, la campagne UGC.
5. **Exigences fonctionnelles** : tableau par module M01–M16, chacune avec **identifiant** (FR-xxx), description, acteur, priorité **MoSCoW**, **critères d'acceptation** testables, statut (✅/⚠️/❌).
6. **Règles de gestion** : paramètres, machines à états (schémas), calculs (commission, Brand Fit, vues prédites, fiabilité, CPM, ROI).
7. **Exigences non fonctionnelles** : sécurité, RGPD, performance, disponibilité, observabilité, accessibilité, i18n, avec un seuil mesurable chacune (NFR-xxx).
8. **Modèle de données** : diagramme entité-relation par groupe (Mermaid) et dictionnaire des principales tables.
9. **Architecture** : diagramme de contexte et de composants, flux de paiement, flux de fichiers, intégrations externes et mode dégradé de chacune.
10. **API** : conventions, authentification, erreurs, idempotence, pagination, liste des familles d'endpoints (renvoyer à `docs/openapi.json` pour le détail).
11. **Interfaces utilisateur** : liste des écrans par application (section 7) avec objectif, données affichées, actions, états (vide/chargement/erreur), règles de droits.
12. **Conformité et juridique** : RGPD, contrats, CGU, paiement et KYC (Stripe), propriété intellectuelle / cession de droits, droit de la consommation et fiscalité des places de marché (**signaler que la TVA et la facturation ne sont pas traitées et qu'un juriste/comptable doit valider**).
13. **Qualité et recette** : stratégie de test, jeux de scénarios d'acceptation de bout en bout, critères de réception, tour de validation Stripe en mode test.
14. **Déploiement et exploitation** : environnements, CI/CD, supervision, sauvegardes, procédures d'incident.
15. **Planning, jalons et organisation** : phases restantes (applications Flutter par phases 0 à 9, vérification des services externes, mise en production), portes de validation, rôles. **Ne chiffre charges et coûts que si je te fournis des hypothèses** ; sinon fournis une structure de chiffrage vide et une estimation par ordre de grandeur clairement étiquetée.
16. **Risques et mesures** : au moins — **indisponibilité de Stripe pour la Tunisie et passage au TND (risque n° 1, bloquant pour le séquestre)**, dépendance au prestataire de paiement retenu, validation des applications Meta/TikTok, démarrage à froid de la marketplace (pas assez de créateurs/marques), absence de données pour entraîner l'IA, litiges et remboursements, conformité juridique, fraude/contournement de la plateforme, contenu illicite, charge d'un lot de 120 offres.
17. **Annexes** : glossaire, énumérations, paramètres, matrice de traçabilité exigences → écrans → endpoints, **liste des points à valider** (reprendre toutes les occurrences de `[À CONFIRMER]` et la liste ❓ de la section 8).

**Consignes de style** : français professionnel et précis ; phrases courtes ; tableaux pour les listes d'exigences ; pas de jargon sans définition (glossaire) ; chaque exigence est **vérifiable** ; cohérence stricte des identifiants et des noms d'états avec ce prompt (les noms de statuts et d'énumérations sont en anglais majuscules, ne pas les traduire). Termine par un court récapitulatif des hypothèses que tu as faites.
