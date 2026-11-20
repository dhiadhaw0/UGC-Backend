# Décisions à valider et reste à faire

Écarts par rapport à la spec, choix faits faute de précision, et éléments non réalisés. Chaque ligne est une décision que
le propriétaire du produit peut confirmer ou renverser ; la colonne « Impact » indique ce que ça coûterait de changer.

## 1. Choix qui s'écartent de la spec ou la complètent

| # | Sujet | Ce qui a été fait | Impact si on change |
|---|---|---|---|
| 1 | Structure des packages | Un dossier par type technique (controller/service/…), imposé par le propriétaire, au lieu d'un package par module. Règles ArchUnit en conséquence. | — (décision prise) |
| 2 | Connexion | La connexion exige un e-mail vérifié. | Faible : un test et une condition. |
| 3 | Paiements UGC | `payments` / `payment_splits` étendues (réservation ou campagne, « exactement une » par CHECK) plutôt que de nouvelles tables. | — (décision prise en phase 7) |
| 4 | Libération de l'escrow | Passage `ESCROWED → RELEASED` (au lieu d'un état intermédiaire supplémentaire). | Moyen : machine à états + historiques. |
| 5 | Panier « BUILD » | Enregistré comme `SuggestedTeam` de source BUILD. | Faible. |
| 6 | Paiement d'une réservation | Possible seulement quand **tous** les membres ont accepté. | Faible mais touche l'expérience marque. |
| 7 | Définition du ROI | Calculé avec le CPM de référence `ugc_benchmark_cpm` (platform_settings). La formule réelle doit être confirmée par le métier. | Faible : un paramètre et une formule. |
| 8 | Tables et endpoints ajoutés | `shedlock`, `stripe_events`, `idempotency_keys`, `files`, `content_reports`, `creator_social_connections`, et les endpoints `/me/export`, `/me/erasure`, `/reports`, `/admin/files`, `/admin/reports`, `/creators/me/social-connections`, … ne figurent pas dans la spec. Aucun nom de la spec n'a été modifié. | Faible. |
| 9 | Chat de campagne | `conversations.booking_id` devient nullable ; une conversation appartient soit à un booking, soit à une campagne (CHECK « exactement un des deux », comme `payments`). | — (même principe que la décision 3) |
| 10 | Litige de campagne | `disputes.booking_id` nullable + `campaign_creator_id` (CHECK « exactement un »). Un litige gèle **la part d'un seul créateur** ; les autres continuent. | Moyen. |
| 11 | Retrait d'un créateur après activation | Nouveau statut `REMOVED` (extension de `CreatorCampaignStatus`). Remboursement **total, sans frais, commission comprise** (choix du propriétaire) ; les frais de traitement Stripe restent à la plateforme. | Faible : un paramètre de frais à ajouter si la règle change. |
| 12 | Pièces jointes du chat | Un message FILE référence un fichier téléversé (`storageKey`), plus une URL libre : toute pièce jointe passe par l'antivirus. Rupture de l'API `fileUrl` → `storageKey` à l'envoi (la lecture garde `fileUrl`, désormais pré-signée). | Faible. |
| 13 | URL des fichiers | Les livrables et pièces jointes sont servis par URL **pré-signée courte**, seulement une fois le fichier analysé et sain. Les médias de portfolio gardent une URL publique du stockage (profil public) : le bucket doit autoriser la lecture publique du préfixe `creators/*/portfolio/`. | Moyen. |
| 14 | Journal IA | `ai_prediction_logs.kind` accepte aussi `VIEWS` et `OPTIMIZE` (une ligne par créateur prévu / par appel d'optimisation). | Faible. |

## 2. Réalisé en phase 10 — mais jamais vérifié contre le vrai service externe

| Sujet | Ce qui existe | Ce qui reste à faire par vous |
|---|---|---|
| Stripe Connect | Tout le code est testé contre un faux Stripe (WireMock). | **Faire un tour complet en mode test Stripe** (onboarding créateur, paiement, webhook, libération, remboursement) avant toute mise en production. |
| Push FCM | `FcmPushSender` (API HTTP v1, OAuth par compte de service, jeton en cache, disjoncteur, oubli des appareils désinscrits) testé contre un faux Google. | Créer le projet Firebase, fournir `FCM_PROJECT_ID` et `FCM_SERVICE_ACCOUNT_BASE64`, mettre `FCM_ENABLED=true`, envoyer un push réel. |
| Relevé des statistiques par API | YouTube (clé de plateforme), TikTok et Instagram (jeton du créateur) : collecteurs, job quotidien, jetons chiffrés, expiration signalée au créateur. Testés contre de faux réseaux. | Obtenir la validation des applications TikTok / Meta (revue d'application), fournir `YOUTUBE_DATA_KEY`, faire envoyer les jetons par l'app mobile. Les portées et les noms de champs doivent être confirmés sur les vraies API. |
| Antivirus | ClamAV (client INSTREAM) testé contre un faux démon **et** contre le vrai moteur (image officielle, chaîne EICAR). | Rien, sinon dimensionner le conteneur (≈ 1,5 Go de mémoire) et surveiller la fraîcheur des signatures. |
| IA : prévision de vues et optimisation de shortlist | Appelées par le Java quand `ai_enabled` est vrai, réponses re-vérifiées, repli sur la formule / les meilleurs scores. Testées contre un faux service. | Livrer le modèle appris (notebook + artefacts dans `ai-service/artifacts/`) : tant qu'il manque, le service répond avec la formule, identique à celle du Java. |

## 3. Toujours non réalisé

| Sujet | État | Pourquoi / proposition |
|---|---|---|
| Modèle IA appris | Absent du dépôt | À fournir (voir plus haut). |
| Collecte automatique de la **première** publication | Le créateur ou la marque saisit une fois l'adresse de la publication ; ensuite le relevé est automatique | Retrouver seul la publication d'un créateur demande une autre autorisation (liste de ses posts) et une règle de rapprochement avec le brief. |
| Rafraîchissement des jetons TikTok / Instagram | Non fait : un jeton refusé marque la connexion `EXPIRED` et prévient le créateur | Demande les identifiants d'application (client id / secret) ; à faire avec la validation des applications. |
| Modération automatique du texte | Non faite : la modération repose sur les signalements des utilisateurs et la décision d'un administrateur | À définir avec le métier (liste de mots, service de modération) ; le texte et les images du chat ne sont pas analysés. |
| Contestation d'un score IA | Non faite | Processus métier à écrire d'abord. |
| Remboursement **partiel** d'un créateur hors litige | Non fait : le retrait est total ; un partage se décide par un litige (`SPLIT`) | Suffisant ; un montant libre est possible si besoin. |
| Facturation, TVA | Non traitées | La commission est un paramètre ; les factures fiscales sont un chantier à part. |
| SpotBugs / Checkstyle | Non ajoutés | ArchUnit + `AccessControlAuditIT` + `ConfigurationAuditTest` + `IndexAuditIT` couvrent l'essentiel. |
| Scrape Prometheus | `/actuator/prometheus` exige un JWT administrateur (15 min) : un Prometheus ne peut pas le lire tel quel | **À décider** : port de gestion interne non exposé + règle de sécurité dédiée, ou jeton de service longue durée. |
| Révocation des jetons d'accès | Seuls les comptes supprimés sont révoqués immédiatement (Redis) ; sinon un jeton reste valable 15 min | Suffisant ; une liste de révocation générale est possible. |
| Application Flutter | Non commencée | Dernier livrable du plan : le prompt de l'app. |

## 4. Choix techniques à connaître

- **Table `shedlock`** : colonnes `TIMESTAMP` (et non `TIMESTAMPTZ`), c'est le schéma imposé par la bibliothèque (exception à la convention du projet).
- **Limitation de débit** : Redis ; si Redis est en panne, les requêtes passent (fail-open) plutôt que de bloquer la plateforme.
- **Adresse IP des clients** : `server.forward-headers-strategy: native` + `TRUSTED_PROXIES` ; sans proxy de confiance correctement configuré, la limite par IP vise l'adresse du proxy.
- **Antivirus fail-closed** : un fichier non enregistré, `PENDING`, `INFECTED` ou `ERROR` n'est jamais servi ni validé ; clamd injoignable bloque les validations (donc les paiements) jusqu'à son retour. En développement l'antivirus est désactivé et les fichiers sont directement `CLEAN`.
- **Durées de conservation proposées** (modifiables sans déploiement, `platform_settings`) : voir le README. Elles doivent être validées par un juriste.
- **RGPD** : l'export et la suppression sont techniquement en place (jetons des réseaux et pièces jointes de chat compris). Politique de confidentialité, mentions légales, base légale par traitement, registre des traitements et durées définitives : **à rédiger par un juriste** ; ce backend ne les remplace pas.
- **Push synchrone** : l'envoi FCM se fait juste après la validation de la transaction, avec des délais courts (2 s / 3 s) et un disjoncteur ; une file d'attente asynchrone serait l'étape suivante si le volume l'exige.

## 5. À relire en priorité (code sensible)

1. **Argent** : `EscrowService` (`refundCampaignCreatorShare`, `settleCampaignCreatorDispute`), `CampaignDisputeService`, `CampaignPaymentService.removeCreator`, migration `V15`.
2. `StripeGateway` (disjoncteur, idempotence, tentatives) et `StripeWebhookService`.
3. `AccountErasureService` (ce qui est anonymisé / conservé, jetons des réseaux, pièces jointes).
4. Fichiers : `FileService` (règle « seul un fichier sain est servi »), `ClamAvScanner`, migration `V13`.
5. Jetons des réseaux : `SocialConnectionService` (chiffrement, révocation), `InsightSyncService`.
6. Migrations `V12` à `V17` (index, antivirus, modération, litiges, journal IA, connexions sociales).
