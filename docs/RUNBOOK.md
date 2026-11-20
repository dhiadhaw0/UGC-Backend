# Runbook d'exploitation — YouGC backend

Les alertes de `ops/prometheus-alerts.yml` renvoient vers les sections ci-dessous. Les logs sont en JSON (profil `prod`,
format ECS) et portent `correlationId` : le même identifiant est renvoyé au client dans l'en-tête `X-Request-Id`, ce qui
permet de retrouver tous les logs d'une requête signalée par un utilisateur.

## Grand livre déséquilibré
Alerte `LedgerUnbalanced` / log `ALERT ledger unbalanced for N payment(s): [...]` (contrôle quotidien `LedgerAuditJob`).
1. Ne rien corriger à la main dans `ledger_entries` (écritures immuables). Noter les `payment_id` du log.
2. Il n'existe pas d'interrupteur applicatif des décaissements. Si l'écart peut encore croître, le plus sûr est de
   couper temporairement l'accès à Stripe (retirer `STRIPE_SECRET_KEY` et redémarrer) : les opérations de paiement
   répondent alors en erreur, sans perte, et reprennent au rétablissement de la clé.
3. Comparer `payments`, `payment_splits` et `ledger_entries` du paiement avec le tableau de bord Stripe (transferts, remboursements).
4. Corriger par une écriture de contre-passation (migration ou script revu par deux personnes), jamais par `UPDATE`.

## Webhooks Stripe
- `invalid_signature` : le secret `STRIPE_WEBHOOK_SECRET` ne correspond pas au point de terminaison configuré dans
  Stripe (ou tentative de falsification). Vérifier le secret ; s'il est correct, regarder l'origine des appels.
- `failed` (log `ALERT Stripe webhook ...`) : l'événement est enregistré, le traitement a échoué, Stripe **rejoue**
  automatiquement. Si l'alerte persiste, lire la cause dans le log (`correlationId`), corriger, puis rejouer l'événement
  depuis le tableau de bord Stripe. Le traitement est idempotent (table `stripe_events`).

## Stripe indisponible
Le disjoncteur s'ouvre après des erreurs répétées ; les opérations de paiement répondent `503` (rien n'est débité de façon
partielle : chaque appel porte une clé d'idempotence). Il se referme seul après la période d'essai
(`yougc.stripe.circuit-open-seconds`). Contrôler https://status.stripe.com, puis la métrique
`yougc_stripe_calls_seconds_count{outcome}`.

## Antivirus
Chaque fichier envoyé (portfolio, livraison, contenu UGC) est enregistré dans `files` (`scan_status`) puis analysé par
ClamAV toutes les 10 secondes. Tant qu'un fichier n'est pas `CLEAN` : aucune URL de téléchargement n'est servie, la
livraison ne peut pas être validée (donc le séquestre n'est pas libéré) et l'approbation automatique attend.
- **clamd injoignable** (`AntivirusUnavailable`) : les fichiers restent `PENDING`, rien n'est perdu ni compté comme échec ;
  relancer le conteneur `clamav` (le premier démarrage télécharge les signatures : compter plusieurs minutes), l'analyse reprend seule.
- **Fichier en `ERROR`** (`FileScanFailed`, log `ALERT file ... could not be scanned`) : l'analyse a échoué 5 fois (fichier trop gros pour
  `StreamMaxLength`, objet absent du stockage…). `GET /api/v1/admin/files?status=ERROR` puis `POST /api/v1/admin/files/{id}/rescan`
  après correction ; sinon demander une révision au créateur.
- **Fichier `INFECTED`** : l'objet est déjà supprimé du stockage, le propriétaire a reçu `FILE_REJECTED`. La marque peut demander une révision.
- `clamd.conf` : `StreamMaxLength` doit rester supérieur à `yougc.storage.max-video-bytes` (500 Mo ; 600 Mo dans les compose).

## Service IA indisponible
Aucune action urgente : le classement UGC bascule sur la formule Java (`source="rules"`) et le brief sur le modèle de texte.
Pour forcer ce mode : `UPDATE platform_settings SET value='false' WHERE key='ai_enabled';`.

## Redis indisponible
- La limitation de débit **laisse passer** (choix : disponibilité plutôt que blocage) — alerte `RateLimiterUnavailable`.
- Le cache des scores IA est ignoré ; le chat temps réel ne se diffuse plus entre instances (les messages restent en base).
- Les jetons révoqués (comptes supprimés) ne sont plus refusés avant expiration de leur jeton d'accès (15 min max).

## Tâches planifiées
Plusieurs instances peuvent tourner : chaque tâche est protégée par ShedLock (table `shedlock`, horloge de la base).
Un verrou resté bloqué après un arrêt brutal expire seul (`lockAtMostFor`, 10 min par défaut). Ne pas supprimer de lignes
à la main sauf incident prolongé.

## Sauvegarde et restauration
- PostgreSQL : sauvegarde logique quotidienne (`pg_dump -Fc`) + archivage WAL si possible. **Tester la restauration** chaque trimestre.
- Fichiers : versionnement du bucket S3. Redis ne contient que du cache et des verrous : aucune sauvegarde nécessaire.
- Flyway applique les migrations au démarrage ; ne jamais modifier une migration déjà appliquée (créer `V{n+1}`).

## Demandes RGPD
- Export : l'utilisateur appelle `GET /api/v1/me/export`.
- Suppression : `POST /api/v1/me/erasure` (mot de passe requis). Le compte est anonymisé ; les écritures comptables,
  paiements, réservations et journaux d'audit sont conservés (obligation légale), sans donnée d'identité.
- Conservation automatique : voir la table dans le README (réglable dans `platform_settings`, clés `retention_*_days`).

## Litige de campagne et retrait d'un créateur
- **Litige** (`POST /ugc/campaign-creators/{id}/disputes`) : seule la part de ce créateur est gelée (approbation refusée en `FUNDS_FROZEN`),
  les autres créateurs continuent. L'administrateur prend le litige en charge puis tranche (`POST /admin/disputes/{id}/resolve`) :
  `BRAND` = part remboursée en totalité et créateur retiré (`REMOVED`) ; `CREATOR` = part libérée ; `SPLIT` = pourcentage rendu à la marque
  (entre 0,01 et 99,99), le reste libéré (commission sur la part libérée seulement).
- **Retrait sans litige** (`POST /admin/ugc/campaign-creators/{id}/refund`, `Idempotency-Key` obligatoire) : remboursement total sans frais de la part
  en séquestre. Impossible si un litige est ouvert, si le contenu FINAL est déjà approuvé ou si la campagne n'est plus active.
- Si la libération échoue (`PAYOUT_ACCOUNT_NOT_READY`, Stripe indisponible), toute la décision est annulée : la rejouer après correction.
- Vérification : `ledger_entries` du paiement équilibré (l'audit quotidien alerte sinon, voir « Grand livre déséquilibré »).

## Modération
Les utilisateurs signalent un message de leurs conversations ou un élément de portfolio (`POST /reports`). La file est dans
`GET /admin/reports?status=OPEN` (avec un aperçu du contenu). `REMOVE_CONTENT` (motif obligatoire) masque le message ou retire l'élément du profil,
clôt les signalements en double, prévient le propriétaire et le signalant, et s'inscrit dans `audit_logs`. Le contenu n'est jamais supprimé
physiquement (preuve). Aucune modération automatique du texte n'est en place.

## Push FCM
`FCM_ENABLED=true` + `FCM_PROJECT_ID` + `FCM_SERVICE_ACCOUNT_BASE64` ; sans eux le push est seulement journalisé. Un jeton refusé par FCM
(désinscrit) est supprimé automatiquement. Surveiller `yougc_fcm_sent_total{outcome}` (`unavailable`, `circuit_open` = FCM injoignable : les
notifications in-app et e-mail continuent). Le compte de service doit avoir le rôle « Firebase Cloud Messaging API Admin ».

## Relevé automatique des statistiques
`INSIGHTS_SYNC_ENABLED=true` active le job (toutes les 6 h ; au plus un relevé par publication toutes les `insight_sync_hours`, pendant
`insight_sync_days`). YouTube : clé de plateforme `YOUTUBE_DATA_KEY` (quota Google : `outcome="unavailable"` en cas de dépassement).
TikTok / Instagram : jeton du créateur (`PUT /creators/me/social-connections/{platform}`) ; un jeton refusé passe la connexion en `EXPIRED` et
prévient le créateur une seule fois. Suivre `yougc_insights_sync_total{platform,outcome}`.

## Premier déploiement — liste de contrôle
0. Faire un tour complet en **mode test Stripe** (jamais fait : tout le code est testé contre un faux Stripe).
1. Générer `JWT_SECRET` (`openssl rand -base64 64`) et `ENCRYPTION_KEY` (`openssl rand -base64 32`) ; les stocker dans le gestionnaire de secrets.
2. Renseigner `ADMIN_EMAIL` / `ADMIN_PASSWORD` pour créer le premier administrateur, démarrer, **puis les retirer de l'environnement**.
3. Déclarer le webhook Stripe `https://<domaine>/api/v1/webhooks/stripe` et copier son secret dans `STRIPE_WEBHOOK_SECRET`.
4. Vérifier `GET /api/v1/health`, puis qu'une requête avec un faux `X-Forwarded-For` n'est pas prise en compte (limite de débit par IP).
5. Vérifier que `/actuator/prometheus` répond `404` depuis Internet (proxy) et `401` sans jeton depuis le réseau interne.
