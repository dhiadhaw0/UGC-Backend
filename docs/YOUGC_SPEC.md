# YouGC — Backend complet de la plateforme UGC

> Source de vérité du projet (transcrite depuis « YouGC — Backend complet de la plateforme UGC », 19 nov. 2026).
> Ne renomme aucune table, colonne, énumération ou endpoint décrits ici.

## 1. Vision et périmètre

YouGC est une marketplace qui met en relation directe des marques et des créatifs, sans agence, avec deux produits sur le même socle technique : des **productions structurées** (équipe de 2 à 8 personnes) et des **campagnes UGC** (10 à 120 créateurs en parallèle). Le backend gère un moteur de réservation guidée, un paiement sécurisé par séquestre (escrow), un chat, la livraison de fichiers et une couche IA (matching, brief, prévision).

### Les 3 acteurs

| Acteur | Ce qu'il fait | Données propres |
|---|---|---|
| Marque (Brand) | Crée un brief, choisit une équipe ou une shortlist, paie, valide les livrables | profil marque, cible d'audience, budget |
| Créateur (Creator) | Publie son profil et ses tarifs, accepte les offres, livre les contenus, est payé | portfolio, tier, scores, audience, disponibilité |
| Administrateur (Admin) | Valide les créateurs, arbitre les litiges, suit les paiements et la qualité | rôle ADMIN, journal d'audit |

### Les deux produits

| | Production structurée (Partie 1) | Campagne UGC (Partie 2) |
|---|---|---|
| Taille | 2 à 8 personnes | 3 à 120 créateurs |
| Réservation | manuelle (BUILD), 3 équipes suggérées (SUGGEST), sur mesure (CURATED) | automatisée : offres en masse, remplacement automatique |
| Brief | 5 questions (objectif, style, lieu, timeline, budget) | assistant en 7 étapes + brief généré par IA |
| Priorité | qualité artistique | performance, volume, ROI |
| Livraison | photos / vidéos approuvées en bloc | draft → révision → final, par créateur |
| Mesure | satisfaction de la marque | vues, engagement, CPM, ROI |

### Périmètre

- **MVP (phases 0 à 6)** : authentification, profils, catalogue, Smart Brief, 3 équipes suggérées par règles, campagnes S/M/L, booking, chat, escrow, livraison et approbation.
- **Phases 7 à 9** : campagnes UGC multi-créateurs, logistique produit, service IA (Brand Fit Score), analytics, rapports et durcissement.
- **Hors périmètre initial** : application d'édition vidéo, marketplace de studios avec calendrier temps réel, paiement par abonnement.

## 2. Stack technique recommandé

Monolithe modulaire Spring Boot (Java 21) + PostgreSQL, un petit service IA en Python, Flutter pour les applications.

| Couche | Choix | Pourquoi |
|---|---|---|
| Langage / framework | Java 21 + Spring Boot 3.x (Web, Data JPA, Security, Validation, WebSocket) | typage fort, écosystème mature, logique métier financière |
| Base de données | PostgreSQL 16 | transactions ACID (escrow), JSONB, index GIN, plein texte |
| Migrations | Flyway | schéma versionné et reproductible |
| Cache / files légères | Redis | sessions de refresh, rate limiting, cache des shortlists, pub/sub du chat |
| Tâches asynchrones | Spring Events + Quartz (ou JobRunr) ; RabbitMQ en phase 5 si la charge l'exige | rappels de deadline, offres en masse, collecte d'insights |
| Stockage fichiers | S3 compatible (AWS S3, Cloudflare R2 ou MinIO en local), URLs pré-signées | upload direct depuis l'app |
| Paiement / escrow | Stripe Connect (comptes créateurs, PaymentIntent avec capture et transferts différés) | KYC, virements, remboursements gérés |
| Chat temps réel | WebSocket STOMP de Spring + Redis pub/sub | groupe par booking, historique en base |
| Notifications | Firebase Cloud Messaging (push) + e-mail (SendGrid ou Postmark) | créateurs surtout sur mobile |
| Service IA | Python 3.12 + FastAPI, LightGBM, sentence-transformers, OR-Tools ; LLM via l'API Claude pour le brief | réutilise le notebook ; scalable séparément |
| Sécurité | JWT (access 15 min + refresh), BCrypt/Argon2, RBAC, Spring Security | rôles BRAND / CREATOR / ADMIN |
| Documentation API | springdoc-openapi (Swagger UI) | génère aussi le client Dart |
| Observabilité | Micrometer + Prometheus + Grafana, logs JSON, Sentry | erreurs, paiements, latence |
| Tests | JUnit 5, Testcontainers (PostgreSQL, Redis), WireMock (Stripe, IA), ArchUnit | tests d'intégration réalistes |
| Conteneurs / CI | Docker, docker-compose en local, GitHub Actions ; déploiement Railway, Render, Fly.io ou AWS ECS | démarrage simple |

Flutter (une base de code iOS/Android/web) avec un client généré depuis OpenAPI. Back-office admin : Flutter web ou React-Admin.

## 3. Architecture globale

Les apps (Flutter Marque, Flutter Créateur, back-office admin) parlent uniquement au backend (HTTPS REST + WebSocket). Le backend Spring Boot (monolithe modulaire, un package par module) est le seul à toucher PostgreSQL, Redis, S3/MinIO, Stripe Connect, le service IA (FastAPI) et FCM (push, e-mail). Les services externes sont appelés avec timeout et repli.

Blocs : Identité (auth, user, profile) · Réservation (catalog, budget, brief, matching, campaign, booking) · Argent et livraison (payment, delivery, review, dispute) · UGC multi-créateurs (ugc, analytics, logistics, offres en masse) · Transverse (chat, notification, admin, audit) · Tâches planifiées (expiration des invitations, rappels, auto-approbation, collecte des insights).

## 4. Modules backend (16)

Un package Java par module ; les modules ne se parlent que par leurs interfaces de service ou par des événements.

### M01 · auth — comptes et sécurité (FR-01)
- Inscription marque ou créateur, vérification d'e-mail par jeton, connexion, déconnexion.
- JWT d'accès (15 min) + refresh token en base (rotation, révocation), réinitialisation du mot de passe.
- Rôles BRAND, CREATOR, ADMIN ; contrôle d'accès par rôle et par propriété de la ressource.
- Verrouillage après plusieurs échecs, journal des connexions, option OAuth (Google, Apple) en phase 2.

### M02 · profile — profils marque et créateur (FR-10)
- Profil marque : entreprise, secteur, site, logo, cible d'audience (géo, âge, genre), budget par défaut.
- Profil créateur : rôle principal et rôles secondaires, bio, localisation, palier de budget, tarifs min et max, années d'expérience, disponibilité.
- Portfolio : upload d'images et de vidéos, titres, ordre d'affichage.
- Disponibilité : créneaux et périodes d'indisponibilité.
- Validation admin d'un créateur (PENDING → VERIFIED / REJECTED).

### M03 · catalog — catalogue de production (référentiel)
- Catégories (Photo, Vidéo, Podcast, UGC, Événement, Campagne), types de production (14 types), complexité (SIMPLE, STANDARD, ADVANCED), modes de réservation autorisés par type, rôles par défaut.
- Lecture seule pour les utilisateurs, administrable par l'admin, données de départ chargées par Flyway.

### M04 · budget — paliers et tarifs (FR-06)
- Trois paliers (BUDGET_FRIENDLY, STANDARD, PREMIUM) et fourchettes de prix par rôle et par palier (table `rate_ranges`).
- Service de calcul : estimation du coût d'une équipe, vérification qu'un tarif créateur reste dans la fourchette de son palier.

### M05 · brief — Smart Brief en 5 questions (FR-02)
- Création en brouillon, sauvegarde par étape, soumission (DRAFT → SUBMITTED).
- Les 5 réponses : objectif, style, lieu, timeline, budget ; taille S/M/L si campagne.
- Validation métier : dates cohérentes, budget compatible avec le type de production.

### M06 · matching — équipes suggérées et Build-Your-Team (FR-03, FR-04)
- SUGGEST : 3 propositions (une par palier) à partir du brief : rôles requis, tier, disponibilité, compatibilité de budget, distance.
- BUILD : recherche et filtres de créateurs (rôle, ville, tarif, note, disponibilité), panier d'équipe, total en direct.
- CURATED : propositions rédigées par un admin ou générées, avec moodboard.
- Phase 1 par règles SQL ; phase 5 : appel au service IA pour classer.

### M07 · campaign — campagnes S / M / L (FR-05)
- Tailles S, M, L avec budget, rôles et livrables prédéfinis (S : 1 000–2 500 € ; M : 3 500–8 000 € ; L : 10 000–25 000 € et plus).
- Génération de 2 à 3 propositions de campagne avec moodboard, description et livrables.

### M08 · booking — réservations
- Création d'un booking à partir d'une proposition ou d'un panier BUILD ; invitation de chaque membre (INVITED → ACCEPTED / DECLINED).
- Machine à états PENDING → CONFIRMED → IN_PROGRESS → DELIVERED → COMPLETED, ou CANCELLED ; historique des changements d'état.
- Remplacement d'un membre qui refuse, délai d'acceptation (expiration automatique), règles d'annulation.

### M09 · chat — messagerie (FR-07)
- Une conversation de groupe par booking, ouverte à la confirmation ; messages texte, fichiers, messages système.
- WebSocket STOMP, accusés de lecture, historique paginé, push si le destinataire est hors ligne.

### M10 · payment — paiement et escrow (FR-08)
- La marque paie à la confirmation (PaymentIntent Stripe) ; fonds bloqués (ESCROWED).
- Libération par créateur après approbation des livrables (transferts Stripe Connect), commission de la plateforme retenue.
- Remboursement total ou partiel (REFUNDED), webhooks Stripe idempotents, grand livre interne (`ledger_entries`).
- Onboarding KYC du créateur (compte Connect) obligatoire avant d'être réservé.

### M11 · delivery — livraison et validation (FR-09)
- Upload par URL pré-signée, enregistrement des fichiers, aperçus ; types DRAFT, FINAL, RAW.
- Revue par la marque : approuver, demander une révision (avec commentaire), compteur de révisions et plafond.
- Approbation automatique après un délai sans réponse (7 jours par défaut).

### M12 · ugc — campagnes UGC multi-créateurs
- Assistant de création en 7 étapes (objectif, produit, audience, formats, budget, ton, calendrier) avec calcul du nombre de créateurs, du budget et du reach estimé.
- Profils UGC enrichis : tier (NANO à CELEB), vues moyennes, engagement, fréquence de publication, audience, scores.
- Shortlist (auto ou manuelle), offres en masse, acceptation ou refus, remplacement automatique, slots de campagne.
- Workflow de livraison par créateur (DRAFT → révision → FINAL), échéances et rappels.

### M13 · analytics — performance (UGC)
- Collecte d'insights par contenu (vues, likes, commentaires, partages, saves) via API des réseaux ou saisie manuelle ; taux d'engagement, CPM, ROI.
- Classement des créateurs, rapport de campagne, export PDF et CSV.

### M14 · logistics — envoi de produits
- Adresse du créateur (chiffrée), expédition, numéro de suivi, confirmation de réception ; la production démarre à la réception.

### M15 · notification — alertes
- Push, e-mail et in-app : nouvelle offre, acceptation, message, livrable à valider, paiement libéré, deadline proche.
- Préférences par utilisateur, modèles de messages FR et EN.

### M16 · admin — back-office
- Validation des créateurs, gestion du catalogue et des tarifs, arbitrage des litiges, suivi des paiements, tableau de bord, journal d'audit, modération.

## 5. Modèle de données complet

~55 tables en 9 groupes. Règles communes : clé primaire `id UUID`, colonnes `created_at` et `updated_at` (TIMESTAMPTZ), colonne `version BIGINT` pour le verrouillage optimiste sur les tables financières et de booking, montants en `NUMERIC(12,2)` avec `currency CHAR(3)` (EUR par défaut), énumérations en `VARCHAR` avec contrainte `CHECK`, distributions d'audience en `JSONB`, aucun effacement physique des données métier (colonne `deleted_at`).

### Groupe A — Identité et profils

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| users | email, password_hash, user_type, first_name, last_name, phone, avatar_url, email_verified, status, last_login_at | email UNIQUE (insensible à la casse) |
| refresh_tokens | user_id, token_hash, expires_at, revoked_at, user_agent, ip | index (user_id), (token_hash) |
| auth_tokens | user_id, type (EMAIL_VERIFY, PASSWORD_RESET), token_hash, expires_at, used_at | index (token_hash) |
| brands | user_id, company_name, industry, website, description, logo_url, location, target_geo, target_age, target_gender (JSONB), default_budget | user_id UNIQUE |
| creators | user_id, display_name, username, bio, primary_role, location, country, budget_tier, rate_min, rate_max, is_available, portfolio_url, experience_years, verification_status, rating_avg, rating_count, tier | user_id UNIQUE ; index (primary_role, country, budget_tier) |
| creator_secondary_roles | creator_id, role | PK (creator_id, role) |
| creator_portfolio_items | creator_id, media_url, media_type, title, description, position | index (creator_id) |
| creator_availability | creator_id, start_date, end_date, kind (AVAILABLE, BLOCKED) | index (creator_id, start_date) |
| creator_payout_accounts | creator_id, stripe_account_id, onboarding_status, charges_enabled, payouts_enabled | creator_id UNIQUE |

### Groupe B — Référentiel (données de départ par Flyway)

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| production_types | name, category, complexity, description, is_campaign, is_active | name UNIQUE |
| production_type_booking_modes | production_type_id, booking_mode | PK (production_type_id, booking_mode) |
| production_type_default_roles | production_type_id, role, is_required, quantity | index (production_type_id) |
| campaign_sizes | size, min_budget, max_budget, min_photos, max_photos, min_videos, max_videos, description | size UNIQUE |
| campaign_size_roles | campaign_size_id, role, quantity | index (campaign_size_id) |
| rate_ranges | role, budget_tier, min_rate, max_rate | UNIQUE (role, budget_tier) |

### Groupe C — Brief et matching

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| briefs | brand_id, production_type_id, objective, style, location, timeline_start, timeline_end, budget_tier, budget_amount, campaign_size, booking_mode, status | index (brand_id, status) |
| suggested_teams | brief_id, name, description, total_cost, budget_tier, moodboard_url, score, status, generated_by (RULES, AI, ADMIN) | index (brief_id) |
| suggested_team_members | suggested_team_id, creator_id, role, rate | UNIQUE (suggested_team_id, creator_id, role) |
| campaign_proposals | brief_id, campaign_size_id, moodboard_url, total_cost, deliverables_description, status | index (brief_id) |

### Groupe D — Booking

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| bookings | brief_id, brand_id, suggested_team_id (nullable), campaign_proposal_id (nullable), booking_mode, status, total_cost, platform_fee, shoot_date, shoot_location, notes, version | index (brand_id, status) |
| booking_members | booking_id, creator_id, role, rate, invite_status, responded_at, expires_at | UNIQUE (booking_id, creator_id, role) |
| booking_status_history | booking_id, from_status, to_status, changed_by, reason, changed_at | index (booking_id) |

### Groupe E — Chat

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| conversations | booking_id, ugc_campaign_id (nullable), created_at | booking_id UNIQUE |
| conversation_participants | conversation_id, user_id, joined_at, last_read_at | PK (conversation_id, user_id) |
| messages | conversation_id, sender_id, content, message_type, file_url, created_at | index (conversation_id, created_at DESC) |

### Groupe F — Paiement et escrow

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| payments | booking_id, brand_id, amount, platform_fee, currency, status, stripe_payment_intent_id, paid_at, version | stripe_payment_intent_id UNIQUE |
| payment_splits | payment_id, creator_id, booking_member_id (ou campaign_creator_id), amount, status, stripe_transfer_id, released_at | index (payment_id) |
| refunds | payment_id, amount, reason, stripe_refund_id, status, created_at | index (payment_id) |
| ledger_entries | payment_id, account (BRAND, ESCROW, CREATOR, PLATFORM), direction (DEBIT, CREDIT), amount, created_at | table append-only, somme des écritures = 0 par paiement |
| stripe_events | stripe_event_id, type, payload (JSONB), processed_at | stripe_event_id UNIQUE (idempotence des webhooks) |

### Groupe G — Livraison

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| deliveries | booking_id, creator_id, status, submitted_at, reviewed_at, review_comment, revision_count | index (booking_id, status) |
| delivery_files | delivery_id, file_url, storage_key, file_type, media_type, size_bytes, uploaded_at | index (delivery_id) |

### Groupe H — UGC multi-créateurs

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| ugc_creator_profiles | creator_id, handle, platform, tier, avg_views, engagement_rate, posting_frequency, audience_geo, audience_age, audience_gender (JSONB), performance_score, reliability_score, acceptance_rate, delivery_time_days, price_per_video, accepts_gifted, accepts_paid, last_synced_at | creator_id UNIQUE ; index (tier), GIN (audience_geo) |
| creator_categories | name | UNIQUE (name) |
| creator_subcategories | category_id, name | UNIQUE (category_id, name) |
| creator_category_mapping | creator_id, category_id, subcategory_id | PK (creator_id, category_id) |
| creator_tags | type (STYLE, TONE, FORMAT, PERSONALITY), value | UNIQUE (type, value) |
| creator_tag_mapping | creator_id, tag_id | PK (creator_id, tag_id) |
| creator_score_history | creator_id, reliability_score, performance_score, late_deliveries, declines, computed_at | index (creator_id, computed_at) |
| ugc_campaigns | brand_id, name, objective, product_type, status, target_reach, budget_total, expected_creators, start_date, end_date, tone, platforms | index (brand_id, status) |
| ugc_briefs | campaign_id, generated_text, tone, guidelines, deliverables (JSONB), generated_by (AI, MANUAL), model_version | campaign_id UNIQUE |
| campaign_creators | campaign_id, creator_id, status, price, estimated_views, brand_fit_score, delivery_deadline, offered_at, responded_at, replaced_by_id | UNIQUE (campaign_id, creator_id) |
| ugc_deliverables | campaign_creator_id, type (DRAFT, FINAL, RAW), file_url, status, revision_count, review_comment, uploaded_at | index (campaign_creator_id) |
| ugc_insights | campaign_creator_id, post_url, views, likes, comments, shares, saves, engagement_rate, source (API, MANUAL), fetched_at | index (campaign_creator_id, fetched_at) |
| ugc_shipping | campaign_creator_id, address (chiffrée), carrier, tracking_number, status, shipped_at, received_at | campaign_creator_id UNIQUE |

### Groupe I — Transverse

| Table | Colonnes principales | Contraintes et index |
|---|---|---|
| notifications | user_id, type, title, body, data (JSONB), read_at, created_at | index (user_id, read_at) |
| notification_preferences | user_id, channel (PUSH, EMAIL, IN_APP), type, enabled | PK (user_id, channel, type) |
| device_tokens | user_id, token, platform (IOS, ANDROID, WEB), last_seen_at | token UNIQUE |
| reviews | booking_id, reviewer_id, reviewee_id, rating, comment | UNIQUE (booking_id, reviewer_id, reviewee_id) |
| disputes | booking_id, opened_by, reason, status, resolution, resolved_by, resolved_at | index (status) |
| audit_logs | actor_id, action, entity_type, entity_id, before, after (JSONB), ip, created_at | index (entity_type, entity_id) |
| ai_prediction_logs | brief_or_campaign_id, creator_id, model_version, features (JSONB), score, created_at | réentraînement et dérive |
| files | owner_id, storage_key, mime_type, size_bytes, scan_status | storage_key UNIQUE |

**Table de configuration** : `platform_settings` (key, value, description, updated_by, updated_at) contient les paramètres métier de la section 10 (délais, commission, plafond de révisions).

## 6. Énumérations et machines à états

Enums Java dans `common.enums` (ou dans leur module), persistées avec `@Enumerated(EnumType.STRING)`.

| Énumération | Valeurs | Utilisée par |
|---|---|---|
| UserType | BRAND, CREATOR, ADMIN | users |
| AccountStatus | ACTIVE, SUSPENDED, DELETED | users |
| VerificationStatus | PENDING, VERIFIED, REJECTED | creators |
| CreativeRole | PHOTOGRAPHER, VIDEOGRAPHER, MODEL, MUA, STYLIST, DA, AUDIO, EDITOR, PRODUCER, UGC_CREATOR, STUDIO | creators, équipes, rôles par défaut |
| ProductionCategory | PHOTO_PRODUCTION, VIDEO_PRODUCTION, PODCAST_INTERVIEW, UGC_CONTENT, EVENT_COVERAGE, CAMPAIGN_PRODUCTION | production_types |
| ProductionComplexity | SIMPLE, STANDARD, ADVANCED | production_types |
| BookingMode | BUILD, SUGGEST, CURATED | briefs, bookings |
| BudgetTier | BUDGET_FRIENDLY, STANDARD, PREMIUM | briefs, creators, rate_ranges |
| CampaignSize | S, M, L | campaign_sizes, briefs |
| BriefStatus | DRAFT, SUBMITTED, MATCHED, BOOKED, CANCELLED | briefs |
| ProposalStatus | PENDING, ACCEPTED, REJECTED | suggested_teams, campaign_proposals |
| ProposalSource | RULES, AI, ADMIN | suggested_teams |
| BookingStatus | PENDING, CONFIRMED, IN_PROGRESS, DELIVERED, COMPLETED, CANCELLED, DISPUTED | bookings |
| MemberInviteStatus | INVITED, ACCEPTED, DECLINED, EXPIRED | booking_members |
| MessageType | TEXT, FILE, SYSTEM | messages |
| PaymentStatus | PENDING, ESCROWED, PARTIALLY_RELEASED, RELEASED, REFUNDED, FAILED | payments |
| SplitStatus | PENDING, RELEASED, REFUNDED | payment_splits |
| LedgerAccount | BRAND, ESCROW, CREATOR, PLATFORM | ledger_entries |
| PayoutOnboardingStatus | NOT_STARTED, PENDING, COMPLETE, RESTRICTED | creator_payout_accounts |
| DeliveryStatus | PENDING, UPLOADED, UNDER_REVIEW, APPROVED, REVISION_REQUESTED | deliveries |
| MediaType | IMAGE, VIDEO, AUDIO, DOCUMENT | portfolio, fichiers |
| ApprovalStatus | PENDING, APPROVED, REJECTED | fichiers livrés |
| CreatorTier | NANO, MICRO, MID, MACRO, CELEB | creators, ugc_creator_profiles |
| CampaignObjective | AWARENESS, UGC_CREATION, CONVERSIONS, EVENT, PRODUCT_SEEDING | ugc_campaigns |
| CampaignStatus | SETUP, MATCHING, ACTIVE, REVIEWING, COMPLETED, CANCELLED | ugc_campaigns |
| CreatorCampaignStatus | PENDING, ACCEPTED, DECLINED, REPLACED, DELIVERED, PAID | campaign_creators |
| DeliverableType | DRAFT, FINAL, RAW | ugc_deliverables |
| DeliverableStatus | PENDING, REVISION, APPROVED | ugc_deliverables |
| TagType | STYLE, TONE, FORMAT, PERSONALITY | creator_tags |
| ShippingStatus | TO_SHIP, SHIPPED, DELIVERED, RECEIVED, LOST | ugc_shipping |
| InsightSource | API, MANUAL | ugc_insights |
| NotificationChannel | PUSH, EMAIL, IN_APP | notifications |
| DisputeStatus | OPEN, UNDER_REVIEW, RESOLVED_BRAND, RESOLVED_CREATOR, SPLIT | disputes |

### Transitions autorisées

Toute autre transition lève une `IllegalStateTransitionException` ; chaque changement écrit une ligne dans l'historique.

- **Booking** : PENDING → CONFIRMED (tous les membres ont accepté et le paiement est ESCROWED) → IN_PROGRESS (première date de tournage atteinte ou premier upload) → DELIVERED (tous les livrables soumis) → COMPLETED (tous approuvés). CANCELLED depuis PENDING ou CONFIRMED. DISPUTED depuis IN_PROGRESS ou DELIVERED.
- **Payment** : PENDING → ESCROWED → PARTIALLY_RELEASED → RELEASED ; ESCROWED ou PARTIALLY_RELEASED → REFUNDED ; PENDING → FAILED.
- **Delivery** : PENDING → UPLOADED → UNDER_REVIEW → APPROVED, ou UNDER_REVIEW → REVISION_REQUESTED → UPLOADED (boucle limitée par le plafond de révisions).
- **Campagne UGC** : SETUP → MATCHING → ACTIVE → REVIEWING → COMPLETED ; CANCELLED possible avant COMPLETED.
- **Créateur de campagne** : PENDING → ACCEPTED → DELIVERED → PAID ; PENDING → DECLINED ou REPLACED (un remplaçant est alors proposé).

**Choix à valider** : le paiement est placé après l'acceptation de tous les membres (sinon il faudrait rembourser si un créateur refuse). La spec initiale plaçait le paiement juste après la création du booking.

## 7. Packages et classes Java

> **Révision (choix du propriétaire du projet)** : l'arborescence ci-dessous (un package par module) est REMPLACÉE par une structure en couches par type technique : `com.yougc.{controller, service, repository, entity, dto, mapper, enums, event, listener, exception, security, config, util}`. Tous les fichiers d'un même type sont dans le même dossier (ex. toutes les entités dans `entity/`). Les 16 modules restent un découpage fonctionnel. Un test ArchUnit impose controller → service → repository → entity. Les noms de tables, colonnes, énumérations et endpoints ne changent pas.

Un seul projet Maven, package racine `com.yougc`. (Arborescence d'origine, à titre indicatif des classes à créer — les classes vont dans les dossiers par type ci-dessus.)

```
com.yougc
├── YouGcApplication.java
├── common/        enums, BaseEntity, ApiError, exceptions, pagination, Money, validators, Clock
├── config/        SecurityConfig, WebSocketConfig, OpenApiConfig, S3Config, StripeConfig, RedisConfig, AsyncConfig
├── auth/          AuthController, AuthService, JwtService, RefreshTokenService, PasswordResetService
├── user/          User, UserRepository, UserService (comptes)
├── profile/       Brand, Creator, PortfolioItem, Availability, PayoutAccount + services + controllers
├── catalog/       ProductionType, CampaignSize, repositories, CatalogController
├── budget/        RateRange, BudgetService (estimation, validation de tarif)
├── brief/         Brief, BriefService, BriefController, BriefValidator
├── matching/      SuggestedTeam, TeamMember, MatchingService, TeamBuilderService, CreatorSearchService, ScoringClient
├── campaign/      CampaignProposal, CampaignProposalService
├── booking/       Booking, BookingMember, BookingStateMachine, BookingService, BookingController
├── chat/          Conversation, Message, ChatService, ChatWebSocketController
├── payment/       Payment, PaymentSplit, Refund, LedgerEntry, EscrowService, StripeGateway, StripeWebhookController
├── delivery/      Delivery, DeliveryFile, DeliveryService, UploadUrlService
├── ugc/           UgcCampaign, UgcBrief, CampaignCreator, UgcDeliverable, UgcCampaignService, ShortlistService, OfferService, BriefGeneratorClient
├── analytics/     Insight, InsightCollector, CampaignReportService, ExportService
├── logistics/     Shipping, ShippingService
├── notification/  Notification, NotificationService, PushSender, EmailSender, templates
├── review/        Review, ReviewService, Dispute, DisputeService
├── admin/         AdminCreatorController, AdminPaymentController, AdminDashboardService, AuditLog
└── ai/            AiScoringClient, AiBriefClient, AiPredictionLog (clients HTTP vers le service Python)
```

| Couche | Rôle | Exemples |
|---|---|---|
| Entités JPA | mapping des tables, état métier, méthodes de transition | `Booking.confirm()`, `Payment.markEscrowed()`, `CampaignCreator.decline()` |
| Repositories | accès aux données (Spring Data) | `CreatorRepository.search(spec, pageable)`, `BookingRepository.findExpiredInvites(now)` |
| Services | logique métier, transactions, événements | `EscrowService.release(bookingId)`, `MatchingService.suggestTeams(briefId)` |
| State machines | seules classes autorisées à changer un statut | `BookingStateMachine`, `PaymentStateMachine`, `DeliveryStateMachine` |
| Contrôleurs REST | validation d'entrée, appel de service, DTO de sortie | `BookingController`, `UgcCampaignController` |
| DTO et mappers | `record` Java + MapStruct ; jamais d'entité dans l'API | `CreateBriefRequest`, `BookingResponse` |
| Événements | communication entre modules | `BookingConfirmedEvent`, `DeliveryApprovedEvent`, `PaymentEscrowedEvent`, `CreatorDeclinedEvent` |
| Planificateurs | tâches récurrentes | `InviteExpiryJob`, `DeadlineReminderJob`, `AutoApproveJob`, `InsightSyncJob`, `ReliabilityRecomputeJob` |
| Clients externes | adaptateurs avec timeout, retry, circuit breaker (Resilience4j) | `StripeGateway`, `AiScoringClient`, `FcmPushSender` |

**Chaîne d'événements principale** : `BriefSubmitted` → matching génère les propositions → `ProposalSelected` → booking créé → `MembersAccepted` → paiement → `PaymentEscrowed` → `BookingConfirmed` → chat créé et notifications → `DeliverySubmitted` → `DeliveryApproved` → `EscrowReleased` → `BookingCompleted` → scores de fiabilité recalculés.

## 8. API REST et WebSocket

Préfixe `/api/v1`, JSON, pagination `?page=&size=&sort=`, erreurs RFC 7807 (`application/problem+json`), identifiants UUID. Endpoints « brand » = rôle BRAND, « creator » = CREATOR, « admin » = ADMIN ; l'accès à une ressource est aussi vérifié par propriétaire.

| Module | Endpoints principaux |
|---|---|
| auth | `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`, `POST /auth/verify-email`, `POST /auth/forgot-password`, `POST /auth/reset-password` |
| profil | `GET/PUT /me`, `GET/PUT /brands/me`, `GET/PUT /creators/me`, `GET /creators/{id}`, `GET /creators` (recherche filtrée), `POST /creators/me/portfolio`, `DELETE /creators/me/portfolio/{id}`, `PUT /creators/me/availability`, `POST /creators/me/payout-account` (lien d'onboarding Stripe) |
| catalogue | `GET /production-types`, `GET /production-types/{id}`, `GET /campaign-sizes`, `GET /rate-ranges` |
| brief | `POST /briefs`, `PUT /briefs/{id}`, `POST /briefs/{id}/submit`, `GET /briefs/{id}`, `GET /briefs` |
| matching | `GET /briefs/{id}/suggested-teams`, `POST /briefs/{id}/suggested-teams/{teamId}/select`, `POST /briefs/{id}/team` (BUILD : panier), `GET /briefs/{id}/campaign-proposals` |
| booking | `POST /bookings`, `GET /bookings`, `GET /bookings/{id}`, `POST /bookings/{id}/members/{memberId}/accept`, `POST /bookings/{id}/members/{memberId}/decline`, `POST /bookings/{id}/cancel`, `GET /bookings/{id}/history` |
| chat | `GET /conversations`, `GET /conversations/{id}/messages`, `POST /conversations/{id}/messages`, `POST /conversations/{id}/read` ; WebSocket `/ws` (STOMP : `/app/chat.send`, abonnement `/topic/conversations/{id}`) |
| paiement | `POST /bookings/{id}/pay` (renvoie le `client_secret`), `GET /bookings/{id}/payment`, `POST /bookings/{id}/refund` (admin), `POST /webhooks/stripe` |
| livraison | `POST /bookings/{id}/uploads/presign`, `POST /bookings/{id}/deliveries`, `POST /deliveries/{id}/approve`, `POST /deliveries/{id}/request-revision`, `GET /bookings/{id}/deliveries` |
| UGC | `POST /ugc/campaigns` (assistant), `PUT /ugc/campaigns/{id}`, `POST /ugc/campaigns/{id}/brief/generate`, `GET /ugc/campaigns/{id}/shortlist`, `POST /ugc/campaigns/{id}/shortlist/confirm`, `POST /ugc/campaigns/{id}/offers`, `POST /ugc/offers/{id}/accept`, `POST /ugc/offers/{id}/decline`, `GET /ugc/campaigns/{id}/dashboard` |
| UGC livraison | `POST /ugc/campaign-creators/{id}/deliverables`, `POST /ugc/deliverables/{id}/approve`, `POST /ugc/deliverables/{id}/request-revision` |
| logistique | `PUT /ugc/campaign-creators/{id}/shipping`, `POST /ugc/campaign-creators/{id}/shipping/received` |
| analytics | `GET /ugc/campaigns/{id}/insights`, `POST /ugc/campaign-creators/{id}/insights`, `GET /ugc/campaigns/{id}/report?format=pdf` ou `format=csv` |
| notifications | `GET /notifications`, `POST /notifications/{id}/read`, `PUT /notifications/preferences`, `POST /devices` |
| avis et litiges | `POST /bookings/{id}/reviews`, `POST /bookings/{id}/disputes` |
| admin | `GET /admin/creators?status=PENDING`, `POST /admin/creators/{id}/verify`, `GET /admin/payments`, `POST /admin/disputes/{id}/resolve`, `GET /admin/dashboard`, `PUT /admin/rate-ranges` |

**Règles transverses** : `Idempotency-Key` obligatoire sur `/pay`, `/refund` et la création de booking ; limitation de débit par IP et par utilisateur (Redis) ; versionnement par préfixe ; schéma OpenAPI publié sur `/v3/api-docs`.

## 9. Service IA

Application FastAPI séparée, appelée uniquement par le backend Spring. Elle charge les artefacts du notebook `YouGC_Brand_Fit_Score.ipynb` (`lgbm_final.joblib`, `meta.joblib`, extracteurs TF-IDF, bi-encoder fine-tuné) et expose 4 fonctions.

| Endpoint IA | Entrée | Sortie | Modèle |
|---|---|---|---|
| `POST /v1/score` | une marque + une liste de créateurs | Brand Fit (0 à 1) et les 6 composantes par créateur | LightGBM + similarités texte |
| `POST /v1/brief/generate` | objectif, audience, produit, formats, budget, ton | brief structuré (texte, guidelines, livrables) en JSON | LLM (API Claude), schéma JSON imposé |
| `POST /v1/predict/views` | créateur + campagne | vues prédites et intervalle | formule d'abord, régression quand l'historique suffit |
| `POST /v1/shortlist/optimize` | scores, prix, tiers, budget, nombre de créateurs, reach cible | liste choisie | optimisation sous contraintes (OR-Tools) |

### Formules

```
BrandFit = 0.35·C + 0.25·S + 0.15·A + 0.15·P + 0.05·R + 0.05·H
VuesPrédites = VuesMoy × MultCatégorie × Tendance × IndiceFiabilité
Fiabilité = 100 − 10 × Retards − 5 × Refus
```

C = catégorie, S = style, A = audience, P = performance, R = fiabilité, H = historique. Ces poids sont ceux du cahier des charges : le modèle appris les remplace en production, et la formule reste le **plan B** codé en Java.

### Intégration avec le backend

1. `AiScoringClient` (Resilience4j : timeout 2 s, 2 essais, circuit breaker) appelle `/v1/score` par lots de 200 créateurs.
2. Si le service IA est indisponible, `FallbackScoringService` calcule la formule à poids fixes en Java et marque la proposition `generated_by = RULES`.
3. Chaque appel écrit une ligne dans `ai_prediction_logs` (features, score, version du modèle).
4. Scores mis en cache dans Redis par couple (marque, créateur) pendant 1 heure.
5. La fiabilité se recalcule côté Java (tâche planifiée + événement de livraison en retard ou de refus) ; elle alimente `creator_score_history`.

### Cycle de vie du modèle
- Artefacts versionnés (`brand_fit/2026-11-19/`) dans le stockage objet ; version chargée via variable d'environnement.
- Réentraînement mensuel dans le notebook, à partir des campagnes réelles : label `fit_score` (accepté/refusé, livré à temps, vues réelles vs prédites, note de la marque).
- Surveillance : écart prédit/observé, part de créateurs sans historique, latence.
- Limite connue : sans campagnes réelles, le modèle est entraîné sur des données synthétiques ; commencer en mode **règles + formule** et activer l'IA après quelques centaines de paires observées.

## 10. Workflows critiques

Valeurs par défaut à valider ; elles vont dans `platform_settings` (modifiable par l'admin), jamais en dur.

| Paramètre | Valeur proposée | Effet |
|---|---|---|
| Délai d'acceptation d'une invitation | 48 h | passé ce délai, EXPIRED et remplacement proposé |
| Révisions incluses par livrable | 2 | au-delà, la marque doit négocier ou ouvrir un litige |
| Approbation automatique | 7 jours sans réponse de la marque | fonds libérés au créateur |
| Commission de la plateforme | 15 % du montant (à décider) | retenue lors de la libération |
| Annulation par la marque avant tournage | remboursement moins frais de traitement | règle à définir avec un avocat |
| Rappel de deadline | 48 h et 24 h avant | notification au créateur |

### Escrow, étape par étape
1. La marque choisit une proposition ; le backend crée le booking (`PENDING`) et les `booking_members` (`INVITED`).
2. Chaque créateur accepte ou refuse dans le délai ; un refus déclenche la recherche d'un remplaçant (même rôle, même palier).
3. Quand tous ont accepté, le backend crée un PaymentIntent Stripe (capture automatique, fonds conservés sur le compte de la plateforme) et renvoie le `client_secret` à l'app.
4. Le webhook `payment_intent.succeeded` passe le paiement en `ESCROWED`, écrit les lignes du grand livre (BRAND → ESCROW), confirme le booking (`CONFIRMED`) et ouvre le chat.
5. À chaque approbation de livrable, `EscrowService.release` crée un transfert Stripe vers le compte connecté du créateur (ESCROW → CREATOR, commission vers PLATFORM) et met le split en `RELEASED`.
6. Quand tous les splits sont libérés, le paiement passe en `RELEASED` et le booking en `COMPLETED`.

### Règles de robustesse
- Tous les appels Stripe et tous les webhooks sont idempotents (`Idempotency-Key`, table `stripe_events`).
- Aucun changement de statut financier sans transaction SQL et sans ligne dans `ledger_entries` ; un test vérifie que la somme des écritures est nulle.
- Verrouillage optimiste (`version`) sur `payments` et `bookings` pour éviter une double libération.
- Un créateur sans compte Connect `payouts_enabled` ne peut pas être invité.

### Booking multi-créateurs (UGC, 3 à 120)
- Offres en lot (job asynchrone, 50 par minute) ; chaque `campaign_creators` a son statut, son prix et son échéance.
- Un refus ou une expiration déclenche `ReplacementService` : prochain créateur de la shortlist dont le Brand Fit est le plus proche, dans la limite du budget restant ; l'ancien passe en `REPLACED`.
- Paiement **par créateur** : un escrow par `campaign_creators` accepté, financé par un dépôt unique de la marque à l'activation de la campagne.
- Le produit est expédié après acceptation ; le délai de livraison court à partir de `RECEIVED`.

### Livraison et révisions
- Upload direct vers S3 par URL pré-signée (limite de taille et de type MIME vérifiés), enregistrement du fichier après confirmation de l'upload, antivirus asynchrone.
- La marque approuve ou demande une révision avec commentaire ; le compteur augmente à chaque demande ; au-delà du plafond, la demande est refusée et un litige peut être ouvert.
- Les fichiers RAW ne sont visibles qu'après paiement libéré (règle à confirmer).

### Annulation, remboursement, litige
- Annulation avant confirmation : aucun paiement, aucune pénalité.
- Annulation après ESCROWED : remboursement selon la règle ci-dessus, `REFUNDED`, notification à tous.
- Litige : booking `DISPUTED`, fonds gelés ; l'admin décide (marque, créateur ou partage) ; la décision déclenche remboursement et/ou libération, tout est tracé dans `audit_logs`.

## 11. Sécurité, conformité, qualité

### Sécurité
- Mots de passe Argon2 ou BCrypt (coût 12) ; JWT signés avec une clé en variable d'environnement, jamais dans le dépôt ; CORS limité aux domaines de l'app.
- Contrôle d'accès à deux niveaux : rôle (`@PreAuthorize`) et propriétaire de la ressource.
- Validation de toutes les entrées (Bean Validation), SQL paramétré (JPA), rate limiting sur login et inscription, en-têtes de sécurité HTTP.
- Fichiers : URLs pré-signées courtes, types MIME et tailles contrôlés, antivirus asynchrone, jamais d'exécution de contenu envoyé.
- Paiement : aucune donnée de carte ne touche le backend (Stripe Elements) ; signature des webhooks vérifiée.
- Secrets dans un gestionnaire (variables Railway / AWS Secrets Manager).

### Conformité (RGPD)
- Consentement et finalités, droit d'accès et d'effacement (anonymisation des comptes supprimés en gardant les écritures comptables), export des données personnelles.
- Adresses de livraison et données de contact chiffrées au niveau colonne ; durées de conservation par table.
- Données d'audience et scores = données personnelles : informer le créateur et permettre la contestation d'un score.
- Mentions légales, CGU, contrat type marque/créateur (cession de droits) : à faire rédiger par un juriste.

### Performance et fiabilité
- Index sur toutes les clés étrangères et filtres de recherche ; pagination partout ; éviter les N+1 (EntityGraph, projections).
- Cache Redis des catalogues et des scores ; tâches lourdes hors du fil de requête.
- Objectifs : < 300 ms pour 95 % des requêtes simples, 2 s pour une shortlist de 200 créateurs.

### Tests

| Type | Outils | À couvrir |
|---|---|---|
| Unitaires | JUnit 5, Mockito | machines à états, calcul de coûts, formules de score, fiabilité |
| Intégration | Spring Boot Test, Testcontainers (PostgreSQL, Redis) | repositories, services transactionnels, sécurité par rôle |
| Contrat | WireMock, Spring Cloud Contract | Stripe, service IA, FCM |
| Architecture | ArchUnit | isolation des modules, pas d'entité dans les contrôleurs |
| Parcours complet | tests d'API de bout en bout | brief → booking → escrow → livraison → libération |
| Charge | k6 ou Gatling | recherche de créateurs, offres en masse (120) |

### Observabilité et livraison continue
- Logs JSON avec identifiant de corrélation, métriques Micrometer (paiements, erreurs Stripe, latence IA), alertes sur échec de webhook et ledger déséquilibré.
- GitHub Actions : build, tests, analyse statique (SpotBugs, Checkstyle), image Docker, déploiement auto en test, manuel en production.
- Trois environnements : local (docker-compose), staging (Stripe test), production.

## 12. Feuille de route

Quatre étapes, chacune fermée par une porte de validation :

1. **Socle** — 0 Fondations · 1 Auth et profils · 2 Catalogue, brief. *Porte : une marque connectée soumet un brief valide.*
2. **MVP production** — 3 Matching, S/M/L · 4 Booking et chat · 5 Paiement escrow · 6 Livraison, admin. *Porte : parcours complet en test (brief, paiement, livraison puis fonds libérés).*
3. **UGC** — 7 Campagnes UGC, offres en masse, logistique. *Porte : campagne de 120 créateurs en test.*
4. **IA et production** — 8 Service IA, analytics · 9 Durcissement. *Porte : audit de sécurité, IA derrière un flag.*

## 13. Méthode de travail avec Claude Code

Un prompt de phase à la fois ; à la fin de chaque phase : tests verts (`./mvnw verify`), commit. Plan avant le code. Relire les migrations Flyway et le code de paiement.

### Règles de code (prompt maître)
1. Chaque module a les sous-packages domain, repository, service, web, event. Un module ne lit jamais les repositories d'un autre : il passe par un service ou un événement. Test ArchUnit obligatoire.
2. Jamais d'entité JPA dans une réponse d'API : DTO en record + MapStruct.
3. Les changements de statut passent uniquement par les classes StateMachine du module ; toute transition interdite lève `IllegalStateTransitionException` ; chaque transition écrit son historique.
4. Argent : BigDecimal, NUMERIC(12,2), jamais double. Toute opération financière est transactionnelle, idempotente et écrit des lignes dans `ledger_entries`.
5. Erreurs d'API au format RFC 7807. Toutes les entrées sont validées. Les contrôles d'accès vérifient le rôle ET le propriétaire.
6. Aucun secret dans le dépôt : variables d'environnement avec un `.env.example`.
7. Chaque fonctionnalité est livrée avec ses tests (unitaires + intégration). Une phase n'est terminée que si `./mvnw verify` passe.
8. Paramètres métier (délais, commission, plafond de révisions) dans `platform_settings`, jamais en dur.

Stack imposée : Java 21, Spring Boot 3.x, Maven, monolithe modulaire `com.yougc` ; PostgreSQL 16 + Flyway, Spring Data JPA, Redis, MapStruct, **Lombok interdit** (records et constructeurs) ; Spring Security + JWT (accès 15 min, refresh avec rotation), Bean Validation, springdoc-openapi ; Stripe Connect (test), S3 compatible (MinIO en local), WebSocket STOMP, Resilience4j ; JUnit 5, Mockito, Testcontainers, WireMock, ArchUnit ; docker-compose pour postgres, redis, minio, mailhog.

### Phase 0 — Fondations
CLAUDE.md (règles + commandes build, test, run, docker), squelette Maven, docker-compose.yml, application.yml avec profils local/test/prod, migration V1 (extensions, platform_settings), configuration de sécurité de base, `GET /api/v1/health`, classe de test de base Testcontainers, tests ArchUnit, workflow GitHub Actions lançant `./mvnw verify`. Aucun module métier.

### Phase 1 — Auth et profils (M01, M02)
Sections 4 (M01, M02), 5 (groupe A), 6 et 8 (auth, profil). Migration Flyway du groupe A ; inscription marque et créateur ; vérification d'e-mail (MailHog en local) ; login ; JWT d'accès + refresh en base avec rotation et révocation ; mot de passe oublié ; verrouillage après 5 échecs ; profils marque et créateur ; portfolio avec upload par URL pré-signée MinIO ; disponibilité ; validation admin d'un créateur ; recherche de créateurs avec filtres (rôle, pays, palier, tarif, disponibilité) et pagination.
*Critères* : un test d'intégration par endpoint ; une marque ne peut pas modifier le profil d'une autre ; test de rotation du refresh token ; OpenAPI affiche tous les endpoints.

### Phase 2 — Catalogue, budget, Smart Brief (M03, M04, M05)
Migrations du groupe B avec données de départ (catégories, 14 types de production, modes de réservation par type, rôles par défaut, tailles S/M/L, fourchettes de prix par rôle et par palier). Si la liste des 14 types ou des tarifs n'est pas dans la spec, la proposer dans le plan et attendre validation. Brief : brouillon, sauvegarde, soumission, validations (dates cohérentes, budget compatible avec le type), BudgetService.
*Critères* : catalogue chargé au démarrage ; tests de validation du brief ; tests du BudgetService.

### Phase 3 — Matching et campagnes S/M/L (M06, M07)
Matching PAR RÈGLES, sans IA : 3 propositions (une par palier), par rôle requis : créateurs disponibles, bon palier, tarifs dans le budget, triés par note puis proximité. Modes BUILD, SUGGEST, CURATED (création par un admin avec moodboard). Campagnes S/M/L : 2 à 3 propositions avec livrables et budget. Interface `ScoringService` (règles aujourd'hui, client IA plus tard) et formule Brand Fit à poids fixes en Java comme plan B.
*Critères* : jeu de test de 30 créateurs ; les 3 propositions respectent le budget ; aucun créateur indisponible proposé ; cas limites (rôle sans créateur disponible).

### Phase 4 — Booking et chat (M08, M09)
Création d'un booking depuis une proposition ou un panier BUILD ; invitations (accepter, refuser, expiration 48 h par tâche planifiée, remplacement) ; BookingStateMachine avec historique ; annulation ; chat de groupe STOMP avec historique paginé et accusés de lecture, créé à l'écoute de `BookingConfirmedEvent` ; message système à la confirmation.
*Critères* : transitions autorisées et interdites ; expiration d'invitation ; WebSocket (envoi, réception, non-participant refusé).

### Phase 5 — Paiement et escrow (M10)
Plan détaillé d'abord. Stripe Connect (test) : onboarding créateur (compte connecté, lien, vérification `payouts_enabled`) ; PaymentIntent après acceptation de tous les membres ; webhook `/webhooks/stripe` avec vérification de signature et idempotence via `stripe_events` ; ESCROWED, confirmation du booking ; libération par créateur via `EscrowService.release` (transfert, commission, split RELEASED) ; remboursement total ou partiel ; PaymentStateMachine ; grand livre append-only.
*Critères* : WireMock pour Stripe ; rejouer 2 fois le même webhook sans double effet ; concurrence (2 libérations simultanées, une seule passe) ; somme du grand livre = 0 après chaque scénario (paiement, libération, remboursement partiel).

### Phase 6 — Livraison, notifications, avis, litiges, admin (M11, M15, M16)
Upload par URL pré-signée avec contrôle taille/type, enregistrement des fichiers, DeliveryStateMachine, approbation et demande de révision avec compteur et plafond (`platform_settings`), approbation auto après 7 jours (tâche planifiée) déclenchant la libération ; notifications (in-app, e-mail, push FCM) pilotées par événements avec préférences ; avis croisés après COMPLETED ; litiges (gel des fonds, résolution admin) ; endpoints admin et `audit_logs`.
*Critères* : parcours bout en bout en test d'API (brief → proposition → booking → paiement → livraison → approbation → libération → COMPLETED) ; plafond de révisions ; approbation automatique avec horloge simulée.

### Phase 7 — UGC multi-créateurs et logistique (M12, M14)
Profils UGC enrichis ; assistant 7 étapes (nombre de créateurs, budget, reach estimé) ; shortlist (tri par règles via ScoringService) ; offres en masse par tâche asynchrone ; accepter, refuser ; ReplacementService ; escrow par créateur financé par un dépôt unique ; livraison DRAFT/FINAL/RAW avec révisions et rappels ; logistique (adresse chiffrée, suivi, réception qui démarre le délai).
*Critères* : campagne de 120 créateurs (offres par lots, aucune en double) ; remplacement après refus dans la limite du budget ; l'adresse n'est jamais renvoyée à un utilisateur non autorisé.

### Phase 8 — Service IA et analytics (M13)
Second projet `ai-service/` (Python 3.12, FastAPI, Docker) : `/v1/score`, `/v1/brief/generate`, `/v1/predict/views`, `/v1/shortlist/optimize`. Charge les artefacts du notebook (dossier `artifacts/brand_fit_model`) ; modèle factice déterministe pour les tests. `/v1/brief/generate` appelle l'API Claude avec sortie JSON validée par schéma Pydantic (clé en variable d'environnement). Côté Spring : AiScoringClient et AiBriefClient (timeout, retry, circuit breaker) ; FallbackScoringService ; cache Redis ; `ai_prediction_logs` ; client IA derrière un feature flag. Analytics : insights (saisie manuelle d'abord), engagement, CPM, classement, rapport PDF et CSV.
*Critères* : WireMock pour le service IA ; repli sur erreur ; test de contrat Java/FastAPI ; scores dans [0,1].

### Phase 9 — Durcissement et livraison
Relecture en auditeur : contrôles d'accès (rôle + propriétaire) sur chaque endpoint, N+1, index manquants, rate limiting, secrets, journalisation sans données personnelles, RGPD (export et suppression de compte), métriques Micrometer et alertes, Dockerfile multi-étapes, docker-compose de production, README, collection de requêtes, schéma OpenAPI final. Lister ce qui reste à décider.

### Prompt complémentaire Flutter
Application Flutter YouGC (iOS, Android, web) à partir du schéma OpenAPI : client Dart généré, Riverpod, go_router, stockage sécurisé des tokens, intercepteur de refresh. Écrans marque : inscription, catalogue, Smart Brief 5 questions, 3 propositions, panier BUILD, paiement Stripe, chat, validation des livrables, assistant UGC 7 étapes, tableau de bord de campagne. Écrans créateur : profil et portfolio, disponibilité, onboarding Stripe, invitations, livraison de fichiers, suivi de paiement. Un écran à la fois avec tests de widgets.
