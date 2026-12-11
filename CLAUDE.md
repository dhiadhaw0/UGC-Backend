# CLAUDE.md — YouGC backend

Marketplace qui met en relation des marques et des créatifs (productions photo/vidéo structurées) et gère des
campagnes UGC de 3 à 120 créateurs, avec paiement par escrow, chat, livraison de fichiers et service IA de matching.

**Source de vérité : [docs/YOUGC_SPEC.md](docs/YOUGC_SPEC.md)** (modules, tables, énumérations, machines à états,
endpoints, workflows). Lis-la avant toute phase. **Ne renomme aucune table, colonne, énumération ou endpoint de la
spec.** Si tu dois dévier ou si la spec est ambiguë : dis-le et pose la question avant de coder.

## Stack imposée
- Java 21, Spring Boot 3.5, Maven (wrapper `./mvnw`), monolithe modulaire, package racine `com.yougc`.
- PostgreSQL 16 + Flyway (`src/main/resources/db/migration/V{n}__*.sql`), Spring Data JPA, Redis, MapStruct.
  **Lombok interdit** (records et constructeurs).
- Spring Security + JWT (accès 15 min, refresh avec rotation), Bean Validation, springdoc-openapi.
- Stripe Connect (mode test), stockage S3 compatible (MinIO en local), WebSocket STOMP (chat), Resilience4j.
- Tests : JUnit 5, Mockito, Testcontainers (PostgreSQL, Redis), WireMock, ArchUnit.
- docker-compose : postgres, redis, minio, mailhog.

## Règles de code
1. **Structure en couches par type technique (choix du propriétaire, remplace le « un package par module » de la spec)** :
   un seul dossier par type, tous les fichiers du même type dedans, quel que soit le module métier :
   `controller/` · `service/` · `repository/` · `entity/` · `dto/` · `mapper/` · `enums/` · `event/` ·
   `listener/` · `scheduler/` · `exception/` · `security/` · `config/` · `util/`. Les modules M01–M16 restent un découpage
   fonctionnel (noms de classes, préfixes), pas un découpage de packages. Dépendances autorisées :
   controller → service → repository → entity ; un contrôleur ne touche jamais un repository ni une entité
   (imposé par `ArchitectureTest`).
2. Jamais d'entité JPA dans une réponse d'API : DTO en `record` + MapStruct.
3. Les changements de statut passent **uniquement** par les classes `StateMachine` du module ; toute transition
   interdite lève `IllegalStateTransitionException` ; chaque transition écrit son historique.
4. Argent : `BigDecimal`/`Money`, `NUMERIC(12,2)`, jamais `double`. Toute opération financière est transactionnelle,
   idempotente et écrit des lignes dans `ledger_entries`.
5. Erreurs d'API au format RFC 7807 (`application/problem+json`, via `ApiError` / `GlobalExceptionHandler`). Toutes les
   entrées sont validées. Les contrôles d'accès vérifient le rôle **ET** le propriétaire de la ressource.
6. Aucun secret dans le dépôt : variables d'environnement + `.env.example`.
7. Chaque fonctionnalité est livrée avec ses tests (unitaires + intégration). Une phase n'est terminée que si
   `./mvnw verify` passe.
8. Paramètres métier (délais, commission, plafond de révisions) dans la table `platform_settings`
   (via `PlatformSettingsService`), jamais en dur.

Conventions : tables à clé `id UUID`, `created_at`/`updated_at` TIMESTAMPTZ, `version BIGINT` sur les tables
financières et de booking (`VersionedEntity`), `deleted_at` (pas de suppression physique), énumérations en
`VARCHAR` + `CHECK`, `@Enumerated(EnumType.STRING)`. Injection par constructeur uniquement. Horloge injectée
(`java.time.Clock`) pour tout ce qui dépend du temps.

## Commandes

| Action | Commande |
|---|---|
| Infra locale (postgres, redis, minio, mailhog) | `docker compose up -d` |
| Arrêter l'infra | `docker compose down` (`-v` pour effacer les données) |
| Lancer l'app (profil `local`) | `./mvnw spring-boot:run` |
| Tests unitaires seuls (`*Test`) | `./mvnw test` |
| Tout : unitaires + intégration (`*IT`) | `./mvnw verify` (Docker requis pour Testcontainers) |
| Un test d'intégration | `./mvnw verify -Dit.test=HealthControllerIT` |
| Compiler sans tests | `./mvnw -DskipTests package` |
| Service IA (FastAPI, `ai-service/`) : tests | `cd ai-service && python -m pytest -q` (voir `ai-service/README.md`) |
| Service IA : docker | `docker compose --profile ai up -d` (variable `AI_SERVICE_TOKEN` requise) |
| Microservice de matching d'équipes (`matching-service/`, port 8001, un modèle = un service) : tests / docker | `cd matching-service && python -m pytest -q` · `docker compose --profile ai up -d matching-service` (`MATCHING_SERVICE_TOKEN`) — voir `matching-service/README.md` |
| Régénérer le schéma OpenAPI publié | `./mvnw verify -Dit.test=OpenApiIT -Dyougc.export-docs=true` puis `python ops/openapi_to_postman.py` |
| Image de production / déploiement | `docker build -t yougc-backend .` · `docker compose -f docker-compose.prod.yml --env-file .env up -d --build` |

Toute nouvelle route doit apparaître dans `docs/openapi.json` (`OpenApiIT` échoue sinon), toute nouvelle variable
d'environnement dans `.env.example` (`ConfigurationAuditTest`), toute clé étrangère doit avoir un index (`IndexAuditIT`),
tout `@Scheduled` un `@SchedulerLock` (`SchedulerLockTest`). Tout fichier envoyé par un utilisateur est enregistré par
`FileService.register` (analyse antivirus) et n'est servi que `CLEAN` (URL pré-signée) ; toute validation qui libère de l'argent passe
par `FileService.requireClean`. Les appels sortants (Stripe, IA, FCM, réseaux sociaux) sont testés contre WireMock et re-vérifient
leurs réponses ; la migration suivante est `V19` (V13 à V18 : fichiers, modération et chat de campagne, litiges de campagne, journal IA,
connexions sociales, langue arabe). Exploitation : `docs/RUNBOOK.md`, alertes : `ops/`.

- Swagger UI : <http://localhost:8080/swagger-ui.html> · OpenAPI : `/v3/api-docs` · Health : `/api/v1/health`
- MinIO console : <http://localhost:9001> · MailHog : <http://localhost:8025>
- Profils : `local` (défaut), `test` (Testcontainers), `prod` (tout vient de l'environnement).

## Marché tunisien (acquis)
- Langues des e-mails et notifications : `fr`, `en`, `ar` (`SupportedLocales`, `NotificationTemplates`, `AuthEmailTemplates`) ; l'inscription accepte `locale`. L'arabe est de l'arabe standard à **faire relire par un locuteur natif**.
- Téléphone : international libre, mais `+216`/`00216` exige exactement 8 chiffres (`PhoneRules`).
- **`TND` n'est PAS géré** : `Cents.of` suppose 2 décimales, le dinar en a 3, les colonnes sont `NUMERIC(12,2)`. L'expression `^[A-Za-z]{3}$` accepte pourtant n'importe quelle devise : une marque qui saisirait `TND` ou `JPY` fausserait les montants Stripe. À restreindre (liste blanche à 2 décimales) ou à refondre — décision sur l'argent, non prise.
- Lectures ajoutées : `GET /creators/me/earnings` (`EarningsService`, paiements encaissés seulement), `GET /bookings/{id}/reviews|disputes`, `GET /ugc/campaign-creators/{id}/disputes`, `GET /ugc/offers/{id}`. **Nommer chaque méthode de contrôleur de façon unique** : le client Dart généré numérote les doublons (`list1`, `list2`…).

## Méthode de travail
- Travail phase par phase (voir sections 12-13 de la spec). Au début de chaque phase : plan de 10 lignes max.
- À la fin de chaque phase : ce qui est fait, ce qui reste, décisions prises, puis un commit clair.
- Relire soi-même les migrations Flyway et le code de paiement.
