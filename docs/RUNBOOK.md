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

## Premier déploiement — liste de contrôle
1. Générer `JWT_SECRET` (`openssl rand -base64 64`) et `ENCRYPTION_KEY` (`openssl rand -base64 32`) ; les stocker dans le gestionnaire de secrets.
2. Renseigner `ADMIN_EMAIL` / `ADMIN_PASSWORD` pour créer le premier administrateur, démarrer, **puis les retirer de l'environnement**.
3. Déclarer le webhook Stripe `https://<domaine>/api/v1/webhooks/stripe` et copier son secret dans `STRIPE_WEBHOOK_SECRET`.
4. Vérifier `GET /api/v1/health`, puis qu'une requête avec un faux `X-Forwarded-For` n'est pas prise en compte (limite de débit par IP).
5. Vérifier que `/actuator/prometheus` répond `404` depuis Internet (proxy) et `401` sans jeton depuis le réseau interne.
