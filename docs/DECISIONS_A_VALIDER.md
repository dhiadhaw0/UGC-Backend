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
| 8 | IA | Utilisée seulement pour la shortlist UGC (Brand Fit) et le brief. Les routes `predict` / `optimize` du service Python existent mais ne sont pas appelées par le Java. | Moyen. |
| 9 | Tables et endpoints ajoutés | Tables `shedlock`, `stripe_events`, `idempotency_keys`, … et endpoints `/me/export`, `/me/erasure` ne figurent pas dans la spec. Aucun nom de la spec n'a été modifié. | Faible. |

## 2. Non réalisé (hors périmètre ou à arbitrer)

| Sujet | État | Pourquoi / proposition |
|---|---|---|
| Collecte automatique des insights (API réseaux sociaux) | Saisie manuelle par le créateur uniquement | Dépend des accès TikTok / Instagram : un projet à part. |
| Antivirus et table `files` | Non faits | Prévoir ClamAV (ou l'analyse du fournisseur S3) avant mise en production publique. |
| Modération de contenu | Non faite | À définir avec le métier (images, textes du chat). |
| Contestation d'un score IA | Non faite | Processus métier à écrire d'abord. |
| Adaptateur FCM (push) | Interface prête, envoi réel non branché | Nécessite un compte Firebase. |
| Chat et litiges au niveau campagne UGC | Non faits (réservations seulement) | Extension naturelle, ~1 phase. |
| Remboursement par créateur après activation | Non fait (voir le service de remboursement de campagne pour ce qui existe) | Règle métier à trancher (qui supporte les frais ?). |
| SpotBugs / Checkstyle | Non ajoutés | ArchUnit + `AccessControlAuditIT` + `ConfigurationAuditTest` couvrent l'essentiel ; à ajouter si l'équipe le souhaite. |
| Scrape Prometheus | `/actuator/prometheus` exige un JWT administrateur (15 min) : un Prometheus ne peut pas le lire tel quel | **À décider** : port de gestion interne (`management.server.port`) non exposé + règle de sécurité dédiée, ou jeton de service longue durée. |
| Révocation des jetons d'accès | Seuls les comptes supprimés sont révoqués immédiatement (Redis) ; sinon un jeton reste valable 15 min | Suffisant ; une liste de révocation générale est possible. |

## 3. Choix techniques à connaître

- **Table `shedlock`** : colonnes `TIMESTAMP` (et non `TIMESTAMPTZ`), c'est le schéma imposé par la bibliothèque (exception à la convention du projet).
- **Limitation de débit** : Redis ; si Redis est en panne, les requêtes passent (fail-open) plutôt que de bloquer la plateforme.
- **Adresse IP des clients** : `server.forward-headers-strategy: native` + `TRUSTED_PROXIES` ; sans proxy de confiance correctement configuré, la limite par IP vise l'adresse du proxy.
- **Durées de conservation proposées** (modifiables sans déploiement, `platform_settings`) : voir le README. Elles doivent être validées par un juriste.
- **RGPD** : l'export et la suppression sont techniquement en place. Politique de confidentialité, mentions légales, base légale par traitement, registre des traitements et durées définitives : **à rédiger par un juriste** ; ce backend ne les remplace pas.
- **Frais Stripe, TVA, facturation** : la commission est un paramètre ; la facturation fiscale (factures, TVA sur la commission) n'est pas traitée.

## 4. À relire en priorité (code sensible)

1. `StripeGateway` (disjoncteur, idempotence, tentatives) et `StripeWebhookService`.
2. `AccountErasureService` (ce qui est anonymisé / conservé).
3. Migration `V12__hardening.sql` (shedlock, durées de conservation, 14 index).
4. `RetentionService` (suppressions physiques paramétrées).
