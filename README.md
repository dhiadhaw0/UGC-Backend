# YouGC — backend

Marketplace qui met en relation des marques et des créatifs (productions photo/vidéo) et gère des campagnes UGC de 3 à 120
créateurs : paiement par escrow (Stripe Connect), chat temps réel, livraison de fichiers, service IA de matching.

Java 21 · Spring Boot 3.5 · PostgreSQL 16 + Flyway · Redis · S3 (MinIO en local) · Stripe Connect · FastAPI (`ai-service/`).

| Document | Contenu |
|---|---|
| [docs/YOUGC_SPEC.md](docs/YOUGC_SPEC.md) | Source de vérité : modules, tables, machines à états, endpoints |
| [docs/openapi.json](docs/openapi.json) | Schéma OpenAPI publié (génération du client Dart) |
| [docs/yougc.postman_collection.json](docs/yougc.postman_collection.json) | Collection Postman (une requête par endpoint) |
| [docs/FLUTTER_PROMPT.md](docs/FLUTTER_PROMPT.md) | Prompt de construction des applications Flutter (Marque, Créateur, back-office) |
| [docs/RUNBOOK.md](docs/RUNBOOK.md) | Exploitation : alertes, incidents, sauvegardes, RGPD, premier déploiement |
| [docs/DECISIONS_A_VALIDER.md](docs/DECISIONS_A_VALIDER.md) | Décisions à valider et reste à faire |
| [CLAUDE.md](CLAUDE.md) | Règles de code du projet |

## Démarrage local

```bash
cp .env.example .env                 # valeurs de développement
docker compose up -d                 # postgres, redis, minio, mailhog
./mvnw spring-boot:run               # profil local
```

Swagger UI <http://localhost:8080/swagger-ui.html> · Health `/api/v1/health` · MinIO <http://localhost:9001> · MailHog <http://localhost:8025>.
Service IA (optionnel) : `AI_SERVICE_TOKEN=… docker compose --profile ai up -d` puis `AI_SERVICE_URL=http://localhost:8000`.

## Tests

| Commande | Portée |
|---|---|
| `./mvnw test` | Tests unitaires (`*Test`) |
| `./mvnw verify` | Unitaires + intégration (`*IT`, Docker requis : Testcontainers PostgreSQL, Redis, MinIO ; WireMock pour Stripe et l'IA) |
| `./mvnw verify -Dit.test=OpenApiIT -Dyougc.export-docs=true` | Régénère `docs/openapi.json` (puis `python ops/openapi_to_postman.py` pour la collection Postman) |
| `cd ai-service && python -m pytest -q` | Tests du service IA |

**Fonctionnalités** : réservations multi-créateurs et campagnes UGC (3 à 120 créateurs), escrow Stripe Connect avec grand livre,
chat de réservation et de campagne (pièces jointes analysées), litiges de réservation et de campagne (part d'un seul créateur gelée),
retrait d'un créateur avec remboursement, modération par signalement, push FCM, relevé automatique des statistiques (YouTube, TikTok,
Instagram), service IA (Brand Fit, brief, prévision de vues, optimisation de shortlist) avec repli sur des formules Java.

Les fichiers déposés (portfolio, livraisons, contenus UGC, pièces jointes du chat) passent par un antivirus ClamAV asynchrone : table `files`,
statuts `PENDING → CLEAN | INFECTED | ERROR` ; seul un fichier sain est téléchargeable (URL pré-signée courte) et validable.
En local l'antivirus est désactivé par défaut (`docker compose --profile av up -d` puis `YOUGC_ANTIVIRUS_ENABLED=true`) ; en
production il est imposé.

Des tests d'audit protègent les règles transversales : `ArchitectureTest` (couches), `AccessControlAuditIT` (chaque route
protégée refuse l'anonyme et le mauvais rôle), `IndexAuditIT` (index sur toutes les clés étrangères), `PerformanceIT`
(pas de N+1, latences), `ConfigurationAuditTest` (secrets, variables documentées, logs sans donnée personnelle).

## Déploiement en production

```bash
cp .env.example .env     # renseigner TOUTES les valeurs : le compose échoue s'il en manque une
docker compose -f docker-compose.prod.yml --env-file .env up -d --build
```

- `Dockerfile` : image multi-étapes (JDK pour compiler, JRE seul pour exécuter, utilisateur non privilégié, `HEALTHCHECK`).
- `docker-compose.prod.yml` : Caddy (TLS automatique) → backend → PostgreSQL + Redis (réseau interne sans accès extérieur, aucun port de base publié). Fichiers : bucket S3 géré.
- Profil `prod` : **aucune valeur par défaut**, tout vient de l'environnement (voir le tableau ci-dessous), logs JSON avec `correlationId`, Swagger UI désactivé, arrêt gracieux.
- Derrière un proxy, `TRUSTED_PROXIES` doit désigner **uniquement** les adresses du proxy : c'est de lui que dépend l'adresse IP utilisée par la limitation de débit.
- Alertes : `ops/prometheus-alerts.yml` (grand livre, webhooks Stripe, disjoncteurs, 5xx, latence, IA). Procédures : [docs/RUNBOOK.md](docs/RUNBOOK.md).
- Premier administrateur : `ADMIN_EMAIL` / `ADMIN_PASSWORD` au premier démarrage, à retirer ensuite.

### Variables d'environnement obligatoires en production

| Variable | Rôle |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL |
| `REDIS_HOST`, `REDIS_PASSWORD` (`REDIS_PORT`, `REDIS_SSL`) | Redis (limitation de débit, cache, relais du chat) |
| `JWT_SECRET` | Signature des jetons (Base64, 32 octets minimum) |
| `ENCRYPTION_KEY` | AES-256-GCM des données sensibles (Base64, 32 octets) |
| `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET` | Stripe Connect |
| `S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` (`S3_BUCKET`, `S3_REGION`) | Stockage des fichiers |
| `TRUSTED_PROXIES` | Regex des adresses des proxys de confiance |
| `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL`, `MAIL_*` | Origines autorisées, liens dans les e-mails, SMTP |

La liste complète et commentée est dans [.env.example](.env.example) ; un test échoue si une variable utilisée n'y figure pas.

## Sécurité en bref

JWT d'accès 15 min + refresh à rotation · rôle **et** propriétaire vérifiés sur chaque ressource · limitation de débit
(connexion 10/min/IP, inscription et récupération 5/10 min/IP, API 300/min) · en-têtes HSTS, CSP, Permissions-Policy ·
erreurs RFC 7807 · webhooks Stripe vérifiés par signature et idempotents · grand livre contrôlé chaque jour ·
`/actuator/**` réservé au rôle ADMIN · aucun secret dans le dépôt.

## Données personnelles (RGPD)

- Export : `GET /api/v1/me/export` (JSON). Suppression : `POST /api/v1/me/erasure` (mot de passe requis) : le compte est
  anonymisé, les fichiers supprimés, les sessions révoquées ; paiements, grand livre, réservations et audit sont conservés sans identité.
- Conservation automatique (job quotidien), modifiable dans `platform_settings` sans déploiement :

| Clé | Donnée | Durée proposée |
|---|---|---|
| `retention_tokens_days` | Jetons de session / vérification expirés | 30 jours |
| `retention_login_events_days` | Historique de connexion (IP, navigateur) | 365 jours |
| `retention_notifications_days` | Notifications in-app | 180 jours |
| `retention_device_days` | Appareils push inactifs | 180 jours |
| `retention_idempotency_days` | Clés d'idempotence | 30 jours |
| `retention_ai_logs_days` | Journal des prédictions IA | 730 jours |
| `retention_stripe_events_days` | Événements Stripe reçus | 90 jours |

Ces durées sont des propositions techniques : elles doivent être validées par un juriste (voir [docs/DECISIONS_A_VALIDER.md](docs/DECISIONS_A_VALIDER.md)).

## Observabilité

`/actuator/prometheus` (ADMIN) expose les métriques HTTP, JVM, pool de connexions et métiers : `yougc_payments_total`,
`yougc_stripe_calls_seconds`, `yougc_stripe_webhooks_total`, `yougc_ledger_unbalanced_payments`, `yougc_ai_scoring_total`,
`yougc_ai_requests_seconds`, `yougc_ratelimit_rejected_total`. Chaque réponse porte `X-Request-Id` (repris dans les logs).
