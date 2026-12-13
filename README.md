# YouGC — backend

Marketplace qui met en relation des marques et des créatifs (productions photo/vidéo, campagnes UGC de 3 à 120 créateurs, missions,
services au forfait, devis) : paiement par escrow (Stripe Connect), chat temps réel, livraison de fichiers, service IA de matching.

Java 21 · Spring Boot 3.5 · PostgreSQL 16 + Flyway · Redis · S3 (MinIO en local) · Stripe Connect · FastAPI (`ai-service/`, `matching-service/`).

| Document | Contenu |
|---|---|
| [docs/YOUGC_SPEC.md](docs/YOUGC_SPEC.md) | Source de vérité d'origine : modules, tables, machines à états, endpoints |
| [docs/openapi.json](docs/openapi.json) | Schéma OpenAPI publié (génération du client Dart) |
| [docs/yougc.postman_collection.json](docs/yougc.postman_collection.json) | Collection Postman (une requête par endpoint) |
| [docs/FLUTTER_PROMPT.md](docs/FLUTTER_PROMPT.md) | Prompt de construction des applications Flutter |
| [docs/RUNBOOK.md](docs/RUNBOOK.md) | Exploitation : alertes, incidents, sauvegardes, RGPD, premier déploiement |
| [docs/DECISIONS_A_VALIDER.md](docs/DECISIONS_A_VALIDER.md) | Décisions à valider et reste à faire |
| [ai-service/README.md](ai-service/README.md) · [matching-service/README.md](matching-service/README.md) | Services Python (IA des campagnes UGC ; classement d'équipes) |
| [CLAUDE.md](CLAUDE.md) | Règles de code du projet |

Le front Flutter est dans le dépôt `UGC-Frontend` (son `CLAUDE.md` détaille aussi les règles métier côté serveur).

## Démarrage local

```bash
cp .env.example .env                 # valeurs de développement
docker compose up -d                 # postgres, redis, minio, mailhog
./mvnw spring-boot:run               # profil local
```

Swagger UI <http://localhost:8080/swagger-ui.html> · Health `/api/v1/health` · MinIO <http://localhost:9001> · MailHog <http://localhost:8025>.

- Le bucket MinIO n'est pas créé automatiquement : `docker exec yougc-minio sh -c "mc alias set l http://localhost:9000 yougc-minio yougc-minio-secret && mc mb --ignore-existing l/yougc-files"`.
- Le front web en développement doit tourner sur le **port 3000** (seule origine CORS autorisée par défaut).
- Services IA (optionnels) : `AI_SERVICE_TOKEN=… docker compose --profile ai up -d` puis `AI_SERVICE_URL=http://localhost:8000` ;
  matching d'équipes : `MATCHING_SERVICE_TOKEN` (port 8001). Sans eux, le backend se replie sur des formules Java.
- Données de démonstration (comptes de test, faux Stripe) : voir `tool/demo/README.md` dans le dépôt front.
- **Compiler hors d'OneDrive** : OneDrive touche `target/` pendant l'écriture et produit des `.class` tronqués. Travailler depuis une copie
  (ex. `C:\build\UGC-Backend`, en copiant `src` et `pom.xml`, jamais `target`) et supprimer `target/classes` après une resynchronisation.

## Tests

| Commande | Portée |
|---|---|
| `./mvnw test` | Tests unitaires (`*Test`) |
| `./mvnw verify` | Unitaires + intégration (`*IT`, **Docker requis** : Testcontainers PostgreSQL, Redis, MinIO ; WireMock pour Stripe et l'IA) |
| `./mvnw verify -Dit.test=OpenApiIT -Dyougc.export-docs=true` | Régénère `docs/openapi.json` (puis `python ops/openapi_to_postman.py` pour la collection Postman) |
| `cd ai-service && python -m pytest -q` | Tests du service IA (idem dans `matching-service`) |

Les tests d'intégration partagent une base au sein d'une même classe : borner toute assertion SQL au paiement ou à la réservation testés.
Des tests d'audit protègent les règles transversales : `ArchitectureTest` (couches), `AccessControlAuditIT` (chaque route protégée
refuse l'anonyme et le mauvais rôle), `IndexAuditIT` (index sur toutes les clés étrangères), `PerformanceIT` (pas de N+1, latences),
`ConfigurationAuditTest` (secrets, variables documentées, logs sans donnée personnelle), `AdminScopesTest` (matrice des rôles d'admin).

## Besoins fonctionnels (back)

Ce que le serveur garantit, par module. Le backend est la **seule source de vérité** : statuts (machines à états), montants,
commissions, droits d'accès et notifications. Les écritures d'argent exigent un en-tête `Idempotency-Key`.

### 1. Comptes et accès
| Réf. | Besoin |
|---|---|
| B-01 | Inscription (marque ou créateur, langue), vérification d'e-mail, connexion, JWT d'accès court + refresh à rotation, mot de passe oublié |
| B-02 | Trois rôles (`BRAND`, `CREATOR`, `ADMIN`) ; rôle **et** propriétaire vérifiés sur chaque ressource (un tiers reçoit 404) |
| B-03 | Rôles d'administration (SUPER, SUPPORT, FINANCE, MODERATION) appliqués par une matrice par rubrique ; **défaut fermé** |
| B-04 | Suspension / réactivation d'un compte avec motif, révocation des jetons, historique non modifiable ; validation de créateurs à l'unité ou par lot (succès partiel) |
| B-05 | Export et effacement des données personnelles (RGPD), conservation automatique configurable |

### 2. Profils, catalogue et découverte
| Réf. | Besoin |
|---|---|
| B-10 | Profils de marque et de créateur ; validation d'un créateur avant visibilité publique |
| B-11 | Portfolio, disponibilités, tarifs par métier (fourchettes administrées), 19 métiers dont 8 de conseil |
| B-12 | Profil enrichi (compétences, langues, secteurs, certifications, études de cas) ; **statistiques et badges calculés** (terminées, taux de réussite, temps de réponse) |
| B-13 | Recherche de créateurs filtrée (métier, lieu, tarif, disponibilité, compétence, langue, secteur, délai, note) |
| B-14 | Favoris (500), listes (20 × 200), récemment consultés, recommandations expliquables ; tout privé à la marque |
| B-15 | Page publique d'une marque (identité, note, délai de paiement moyen, missions ouvertes ou pourvues) ; avis publics avec réponse unique du créateur |

### 3. Productions (réservations)
| Réf. | Besoin |
|---|---|
| B-20 | Briefs de production : brouillon fusionnable, validation par champ (422 `BRIEF_INVALID`), soumission qui lance le **matching** |
| B-21 | Propositions d'équipe classées (formule Java, ou modèle LightGBM via `matching-service`, avec repli) ; panier BUILD (8 créateurs max) |
| B-22 | Réservation multi-créateurs (invitation, acceptation / refus, annulation) avec machine à états et historique |
| B-23 | Réservations directes issues d'une mission, d'un service au forfait, d'un devis ou d'un engagement mensuel (`sourceType`) |
| B-24 | Livraisons par créateur (brouillon / final / brut), révisions limitées, approbation ou demande de changement |
| B-25 | Avis de la marque sur chaque créateur et du créateur sur la marque (uniquement après `COMPLETED`) |
| B-26 | Litiges de réservation : gel des fonds, décision de l'admin (pourcentage), historique |

### 4. Campagnes UGC (3 à 120 créateurs)
| Réf. | Besoin |
|---|---|
| B-30 | Création par grandeur (créateurs, budget ou portée), estimation de plan, brief IA, **Brand Fit** et optimisation de la présélection (repli Java) |
| B-31 | Présélection, offres différées, acceptation par créateur, paiement de la campagne en séquestre |
| B-32 | Expédition de produit (adresse, transporteur, suivi, reçu / perdu) ; dépôt de contenus refusé tant que le produit n'est pas reçu |
| B-33 | Revue des contenus, statistiques (relevé YouTube / TikTok / Instagram), ROI, CPM, engagement, rapport PDF / CSV |
| B-34 | Litige sur la part d'un seul créateur ; retrait d'un créateur avec remboursement |

### 5. Place de marché
| Réf. | Besoin |
|---|---|
| B-40 | Missions : publication, candidatures, embauche (ferme la mission, refuse les autres) |
| B-41 | Services au forfait : formules, commande avec consignes |
| B-42 | Devis : demande, offre, expiration automatique, acceptation ; une **conversation** par devis |
| B-43 | Engagements mensuels : proposition, cycles, réservation par cycle (`RetainerCycleJob`) |

### 6. Argent
| Réf. | Besoin |
|---|---|
| B-50 | **Escrow** : paiement (Stripe Connect via l'interface `PaymentGateway`), grand livre à écritures doubles toujours équilibré, libération par part |
| B-51 | Commission de la plateforme calculée côté serveur, **taux figé** à la création du paiement ; formule d'abonnement et avantages (promo, parrainage) = taux le plus bas, sans cumul |
| B-52 | Devises EUR et TND (précision par devise, montant trop précis refusé) ; une seule devise de plateforme à la fois |
| B-53 | Remboursements total / partiel, idempotents ; webhooks signés et idempotents |
| B-54 | Compte de versement du créateur (Stripe) **ou** portefeuille interne (crédit à la libération, retrait manuel validé par l'admin) |
| B-55 | Pourboires, abonnements de marque (période mensuelle payée à la main), codes promo, parrainage marque → marque |
| B-56 | Retenue à la source optionnelle (taux, base NET / GROSS, exonération) et **certificat** ; factures de commission et relevés numérotés, immuables |
| B-57 | Mode agence : parts en points de base figées, répartition à la libération, versement direct à chaque membre |
| B-58 | Contrôles internes quotidiens (grand livre, séquestre = parts en attente, retraits = retenues), jamais corrigés automatiquement |

### 7. Collaboration de projet
| Réf. | Besoin |
|---|---|
| B-60 | Tableau de projet : jalons (soumission, approbation, changements demandés, verrouillage), tâches, fil de validation non modifiable, rappels |
| B-61 | Fichiers partagés versionnés, commentaires horodatés / par page / par repère, droit de suppression renvoyé par le serveur (`canDelete`) |
| B-62 | Contrats de cession de droits : modèle administré FR / EN, signature avec empreinte SHA-256 (acceptation électronique simple), PDF |
| B-63 | Rendez-vous (lien visio généré), invitations, conflits, rappels, calendrier fusionné, export `.ics` |
| B-64 | Chat de réservation, de campagne et de devis (REST pour l'envoi, STOMP pour recevoir), pièces jointes analysées |

### 8. Administration et contenu
| Réf. | Besoin |
|---|---|
| B-70 | Tableaux de bord par rôle d'admin, alertes, croissance, tops par nombre |
| B-71 | Catalogue en écriture (types de production, tailles de campagne), paramètres de la plateforme lus et modifiés, audit avant / après |
| B-72 | Contenu public (FAQ, articles, légal, pages métier) en FR / EN / AR avec repli en français ; chiffres publics et témoignages publiés avec accord |
| B-73 | Signalements, modération, support (tickets, médiation), journal d'audit |
| B-74 | Accueil guidé : checklist calculée à chaque appel, sans état stocké |

### 9. Fichiers et notifications
| Réf. | Besoin |
|---|---|
| B-80 | Envoi par URL pré-signée, antivirus asynchrone, lien de téléchargement seulement pour un fichier `CLEAN` |
| B-81 | Notifications in-app, push FCM et e-mails HTML localisés (FR / EN / AR), préférences par famille, rappels planifiés |

### Exigences transverses
Erreurs RFC 7807 avec code stable · limitation de débit · journaux sans donnée personnelle · idempotence des opérations d'argent ·
migrations Flyway versionnées · métriques et alertes (voir Observabilité) · build reproductible hors OneDrive.

Les fichiers déposés (portfolio, livraisons, contenus UGC, pièces jointes du chat, fichiers de projet) passent par un antivirus ClamAV
asynchrone : table `files`, statuts `PENDING → CLEAN | INFECTED | ERROR` ; seul un fichier sain est téléchargeable (URL pré-signée
courte) et validable. En local l'antivirus est désactivé par défaut (`docker compose --profile av up -d` puis
`YOUGC_ANTIVIRUS_ENABLED=true`) ; en production il est imposé.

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
- Le front web demande que le serveur renvoie `index.html` pour toute route inconnue.

### Variables d'environnement obligatoires en production

| Variable | Rôle |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL |
| `REDIS_HOST`, `REDIS_PASSWORD` (`REDIS_PORT`, `REDIS_SSL`) | Redis (limitation de débit, cache, relais du chat) |
| `JWT_SECRET` | Signature des jetons (Base64, 32 octets minimum) |
| `ENCRYPTION_KEY` | AES-256-GCM des données sensibles (Base64, 32 octets) |
| `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET` | Stripe Connect |
| `PAYMENTS_PROVIDER` | Passerelle de paiement active (`STRIPE`) ; le démarrage échoue si la valeur est inconnue |
| `S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` (`S3_BUCKET`, `S3_REGION`) | Stockage des fichiers |
| `TRUSTED_PROXIES` | Regex des adresses des proxys de confiance |
| `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL`, `MAIL_*` | Origines autorisées, liens dans les e-mails, SMTP |
| `MEETINGS_BASE_URL` | Serveur de visio des rendez-vous (défaut `https://meet.jit.si`, service public tiers : préférer une instance auto-hébergée) |

La liste complète et commentée est dans [.env.example](.env.example) ; un test échoue si une variable utilisée n'y figure pas.
`STRIPE_API_BASE` ne sert qu'à la démo locale (faux Stripe) : ne jamais la renseigner en production.

## Sécurité en bref

JWT d'accès 15 min + refresh à rotation · rôle **et** propriétaire vérifiés sur chaque ressource · rôles d'administration par rubrique ·
limitation de débit (connexion 10/min/IP, inscription et récupération 5/10 min/IP, API 300/min) · en-têtes HSTS, CSP,
Permissions-Policy · erreurs RFC 7807 · webhooks Stripe vérifiés par signature et idempotents · idempotence obligatoire sur les
opérations d'argent · grand livre contrôlé chaque jour · `/actuator/**` réservé au rôle ADMIN · aucun secret dans le dépôt.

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
