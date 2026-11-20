# Prompt — Applications Flutter YouGC (Marque, Créateur) et back-office

> À donner tel quel à l'agent qui construit les applications. Le contrat est `docs/openapi.json` (126 requêtes, `docs/yougc.postman_collection.json`),
> la spec fonctionnelle est `docs/YOUGC_SPEC.md`, l'exploitation `docs/RUNBOOK.md`. **Ne jamais inventer un endpoint ou un champ** : tout
> vient d'`openapi.json`. Si quelque chose manque ou est ambigu, le dire et poser la question avant de coder.

## 1. Mission

Construire deux applications mobiles Flutter (iOS + Android) — **YouGC Marque** et **YouGC Créateur** — et une interface d'administration web
(Flutter web) qui parlent **uniquement** au backend Spring Boot (HTTPS REST + WebSocket STOMP). Le backend est terminé et testé (283 tests unitaires, 458
d'intégration) ; l'app n'a aucune logique métier d'argent : elle affiche l'état renvoyé par le serveur et envoie des commandes.

## 2. Règles de travail (comme pour le backend)

- Travail **phase par phase** (section 9). Au début de chaque phase : plan de 10 lignes maximum. À la fin : ce qui est fait, ce qui reste, les
  décisions prises, puis un commit clair. **Ne jamais pousser.**
- Chaque fonctionnalité est livrée avec ses tests (widget + unitaires + au moins un test d'intégration par parcours). Une phase n'est terminée que si
  `flutter analyze` (zéro avertissement) et `flutter test` passent.
- Aucun secret dans le dépôt. Aucune donnée personnelle dans les logs. Aucune clé d'API tierce en dur.
- Le français est la langue par défaut, l'anglais est fourni (fichiers ARB, `flutter gen-l10n`). Aucun texte en dur dans les widgets.

## 3. Stack imposée

- Flutter stable récent, Dart 3 (null safety, `sealed class`, `records`). Monorepo `melos` : `packages/api_client`, `packages/core`,
  `packages/design_system`, `apps/brand`, `apps/creator`, `apps/admin_web`.
- État : **Riverpod** (`riverpod_generator`). Navigation : **go_router** avec redirections par état d'authentification et par rôle.
- Client API **généré** depuis `docs/openapi.json` (`openapi_generator` ou `swagger_parser` + `dio`) dans `packages/api_client` ; ne rien écrire à la main
  qui puisse être généré. Modèles immuables (`freezed` + `json_serializable`).
- Réseau : `dio` avec intercepteurs (jeton, rafraîchissement, erreurs, idempotence, journal sans données personnelles).
- Stockage sécurisé des jetons : `flutter_secure_storage`. Push : `firebase_messaging`. Temps réel : client STOMP (`stomp_dart_client`).
- Paiement : **Stripe Payment Sheet** (`flutter_stripe`) avec le `client_secret` renvoyé par le backend (mode test d'abord).
- Tests : `flutter_test`, `mocktail`, `golden_toolkit` pour les écrans clés, `integration_test` + faux serveur (`mockito`/`dio` adapter) ; un job de
  CI qui régénère le client depuis `openapi.json` et échoue en cas de dérive (`git diff --exit-code`).

## 4. Contrat API à respecter (les pièges)

**Authentification.** `POST /api/v1/auth/login` renvoie `accessToken` (15 min), `refreshToken` (rotation), `expiresIn`, `user`. Envoyer
`Authorization: Bearer <accessToken>`. Sur `401`, un seul rafraîchissement (`POST /auth/refresh`) **sérialisé** (un verrou : plusieurs requêtes en échec
n'en déclenchent qu'un), puis rejouer la requête ; si le rafraîchissement échoue, déconnecter proprement. La connexion exige un e-mail vérifié
(`/auth/verify-email`, `/auth/resend-verification`) ; un compte supprimé voit ses jetons refusés immédiatement.

**Erreurs.** Toutes les erreurs sont du **RFC 7807** (`application/problem+json`) avec `status`, `title`, `detail` et un champ **`code` stable** (ex.
`VALIDATION_FAILED`, `FILE_NOT_SCANNED`, `FUNDS_FROZEN`, `RATE_LIMITED`) ; la validation ajoute `errors: [{field, message}]`. Écrire un `ApiFailure`
typé et **mapper les `code` vers des messages localisés** ; ne jamais afficher `detail` brut à l'utilisateur. `429` : lire `Retry-After`.

**Idempotence.** `Idempotency-Key` (UUID v4 généré une fois par intention, **réutilisé aux nouvelles tentatives**) est obligatoire sur : création de
booking, `POST /bookings/{id}/pay`, `POST /ugc/campaigns/{id}/pay`, remboursements. Générer la clé quand l'utilisateur appuie sur le bouton, la conserver
tant que l'opération n'est pas confirmée.

**Argent.** Les montants sont des décimaux : jamais de `double` pour calculer ; utiliser `Decimal` (package `decimal`) ou des centimes entiers, et
afficher avec `intl`. L'app **ne calcule ni commission ni remboursement** : elle affiche ce que le serveur renvoie.

**Pagination.** `?page=&size=&sort=` ; enveloppe `{content, page, size, totalElements, totalPages}`. Listes infinies avec `infinite_scroll_pagination`.

**Fichiers (important).** Flux unique : (1) `POST …/uploads/presign` (type MIME + taille) → `uploadUrl`, `headers`, `storageKey` ; (2) `PUT` direct
vers `uploadUrl` avec exactement ces en-têtes et le type MIME signé ; (3) enregistrer avec la `storageKey` (livraison, contenu UGC, portfolio, message
FILE). Chaque fichier a un **`scanStatus`** : `PENDING` (analyse en cours : afficher « vérification en cours », **pas de lien**), `CLEAN` (lien
`fileUrl` pré-signé **valable quelques minutes** : ne jamais le mettre en cache durablement, redemander la liste), `INFECTED` (fichier refusé et supprimé),
`ERROR`. Valider côté app taille et type avant d'envoyer (images 15 Mo, vidéos 500 Mo ; JPEG/PNG/WebP/GIF, MP4/MOV/WebM, MP3/WAV/M4A, PDF).
Un envoi par morceaux avec progression et reprise sur erreur réseau.

**Temps réel.** WebSocket `…/ws`, STOMP, en-tête `Authorization: Bearer <JWT>` à la connexion. Abonnement `/topic/conversations/{id}` ; envoi
`/app/chat.send` ; erreurs par utilisateur sur `/user/queue/errors`. Événements : `MESSAGE`, `READ`, `UPDATED` (un message déjà reçu a changé :
pièce jointe analysée, message retiré par la modération → **remplacer** le message local). Reconnexion avec backoff ; l'historique REST reste la
source de vérité (resynchroniser à la reconnexion). Un message `hidden=true` s'affiche « Message retiré par la modération ».

**Notifications.** `POST /devices` enregistre le jeton FCM (à chaque lancement et à chaque rotation de jeton) ; les notifications in-app viennent de
`/notifications` (`unread-count`, `read`, `read-all`, préférences par canal et par type). Le `type` + `data` d'un push servent à ouvrir le bon écran
(lien profond). Ne jamais mettre de donnée sensible dans la charge utile affichée.

**Rôles et visibilité.** Trois profils : `BRAND`, `CREATOR`, `ADMIN`. L'app Marque et l'app Créateur refusent la connexion d'un autre rôle (message
clair). Un `404` sur une ressource d'autrui est normal (le serveur ne révèle pas l'existence) : afficher « introuvable ».

**Autres.** Limitation de débit (`X-RateLimit-*`, 429). Les statuts affichés (booking, livraison, paiement, campagne, créateur de campagne, litige)
sont des **énumérations du serveur** : une table de correspondance statut → libellé/couleur/icône localisés, avec un repli « inconnu » (le serveur peut
ajouter une valeur : l'app ne doit pas planter).

## 5. App Marque — écrans

1. **Inscription / connexion / vérification e-mail / mot de passe oublié.** Onboarding profil marque (`/brands/me`).
2. **Découverte des créateurs** (`/creators`, filtres rôle, tarif, ville, note, disponibilité) et fiche créateur (`/creators/{id}`, portfolio : photos et
   vidéos ; un élément de portfolio signalable).
3. **Brief de production** (`/briefs`) : assistant en étapes (type de production, objectif, style, lieu, dates, budget, mode de réservation), brouillon
   enregistré, soumission, **équipes suggérées** (`suggested-teams`) ou équipe construite (`team`), propositions de campagne
   (`campaign-proposals`), choix. Afficher les erreurs de règle métier (`RuleViolation`) champ par champ.
4. **Réservations** (`/bookings`) : liste, détail, membres (invitations acceptées/refusées/expirées), historique des statuts, annulation, **paiement**
   (Payment Sheet, séquestre, parts par créateur), **livraisons** (revue des fichiers, `approve`, `request-revision` avec le plafond de révisions affiché),
   **litige**, avis croisés après achèvement.
5. **Campagnes UGC** (`/ugc/campaigns`) : création (estimation `estimate`, brief généré `brief/generate`), **shortlist** classée par Brand Fit (afficher la
   source `scoredBy` : IA ou règles), confirmation, offres en masse et suivi des acceptations, **paiement du dépôt**, tableau de bord (progression,
   séquestre, atteinte estimée, contenus à relire), relecture des contenus (DRAFT/FINAL, révision, approbation — **bloquée tant que `scanStatus` ≠ CLEAN**),
   logistique (expédition du produit, réception), **insights** et rapport (`report?format=csv|pdf`, ouverture du fichier avec le partage système),
   annulation, **litige sur la part d'un créateur** (`/ugc/campaign-creators/{id}/disputes`), chat d'équipe.
6. **Chat** : une conversation par réservation et par campagne, pièces jointes (flux fichiers ci-dessus), accusés de lecture, **signaler un message**
   (`POST /reports`).
7. **Notifications, préférences, profil et réglages** (langue, canaux), **export de mes données** (`GET /me/export`), **suppression du compte**
   (`POST /me/erasure` avec mot de passe ; afficher les engagements ouverts renvoyés dans la réponse `422`).

## 6. App Créateur — écrans

Inscription créateur (rôle principal, ville, tarifs) ; profil et **portfolio** (ajout par flux fichiers, réordonnancement, suppression) ; **disponibilités** ;
**compte de paiement** (`/creators/me/payout-account` : lien d'onboarding Stripe Connect dans un navigateur intégré, état `payouts_enabled`) ; profil UGC
(`PUT /creators/me/ugc-profile`) ; **invitations** (accepter/refuser avant l'échéance, compte à rebours) ; **offres de campagne** (`/ugc/offers`) ;
missions en cours avec échéances et rappels ; **dépôt des livrables** (DRAFT, FINAL, RAW) avec progression d'envoi, statut d'analyse et motif d'un refus de
fichier (`FILE_REJECTED`) ; demandes de révision ; suivi de l'expédition du produit (adresse de livraison saisie par le créateur, jamais conservée en clair
côté app) ; **saisie des statistiques** de publication (`/insights`) et **connexion aux réseaux** (`/creators/me/social-connections` : obtenir le jeton avec
le SDK TikTok / Instagram, l'envoyer au serveur, ne **jamais** le stocker sur l'appareil ; afficher l'état `ACTIVE`/`EXPIRED` et proposer de se reconnecter) ;
paiements reçus ; litiges ; avis ; chat ; notifications ; export / suppression des données.

## 7. Back-office web (ADMIN)

Tableau de bord (`/admin/dashboard`) ; validation des créateurs ; briefs et équipes curées ; paiements et séquestre ; **litiges** (booking et
campagne : prise en charge, décision `BRAND` / `CREATOR` / `SPLIT` avec pourcentage 0,01–99,99) ; **retrait d'un créateur avec remboursement**
(`/admin/ugc/campaign-creators/{id}/refund`, motif obligatoire, `Idempotency-Key`, confirmation en deux étapes : opération financière) ; **modération**
(`/admin/reports` : aperçu du contenu, rejeter ou retirer avec motif) ; **fichiers** (`/admin/files`, statuts d'analyse, relance d'un fichier en `ERROR`) ;
paramètres de la plateforme et grille de tarifs ; journal d'audit. Tables triables et filtrables, export CSV, aucune action destructrice sans confirmation.

## 8. Qualité, accessibilité, sécurité

- Thème clair/sombre, Material 3, typographie dynamique, contrastes AA, `Semantics` sur toutes les actions, cibles tactiles ≥ 48 dp, aucun état
  transmis par la couleur seule.
- Hors ligne : lecture du dernier état en cache (lecture seule, bandeau « hors ligne »), **aucune écriture financière hors ligne**. Les envois de
  fichiers reprennent après une coupure.
- États vides, chargement (squelettes), erreurs récupérables (« Réessayer ») sur chaque écran ; aucune exception non gérée.
- Sécurité : épinglage de certificat optionnel en production, pas de capture d'écran sur les écrans de paiement, jetons dans le stockage sécurisé,
  suppression des jetons à la déconnexion, `obfuscate` + `split-debug-info` en release, aucune journalisation de jeton, d'e-mail ni d'adresse.
- Performance : images redimensionnées côté serveur ou `cached_network_image` avec clé **sans** la partie signée de l'URL ; vidéos en streaming avec
  `video_player`/`chewie`, aperçu avant lecture ; listes virtualisées.

## 9. Phases

0. **Fondations** : monorepo, CI, client API généré, intercepteurs (jeton, rafraîchissement sérialisé, erreurs 7807, idempotence), design system, i18n,
   thème, stockage sécurisé, go_router + gardes de rôle. *Critères* : tests des intercepteurs (rafraîchissement concurrent, `429`, `problem+json`).
1. **Identité** : inscription, connexion, vérification, mot de passe oublié, profils marque et créateur, portfolio, compte de paiement.
2. **Catalogue, briefs, réservations** : parcours marque complet jusqu'à la confirmation, invitations côté créateur.
3. **Paiement et séquestre** : Payment Sheet (mode test), parts, remboursement affiché, webhooks vus comme changements d'état.
4. **Livraisons et fichiers** : flux d'envoi, statuts d'analyse, revue, révisions, litiges, avis.
5. **Chat et notifications** : STOMP, pièces jointes, signalement, push FCM, liens profonds, préférences.
6. **Campagnes UGC** : création, shortlist, offres, dépôt, relecture, logistique, tableau de bord, litige de part.
7. **Analytics** : insights manuels et automatiques, connexion aux réseaux, rapport.
8. **Admin web** : toutes les vues de la section 7.
9. **Finition** : accessibilité, performance, hors ligne, confidentialité (export/suppression), publication (signature, fiches des stores, politique de
   confidentialité fournie par un juriste), vérification de bout en bout contre un backend réel en mode test Stripe.

## 10. Livrables attendus à chaque phase

Code + tests verts, `flutter analyze` propre, captures (ou goldens) des écrans nouveaux, liste des endpoints utilisés et des `code` d'erreur gérés,
décisions prises et questions ouvertes. Une phase qui touche un parcours d'argent s'arrête pour relecture humaine avant la suivante.
