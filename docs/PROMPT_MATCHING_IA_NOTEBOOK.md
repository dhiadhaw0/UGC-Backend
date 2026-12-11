# Prompt — Dataset + notebook Colab « Matching des équipes de production par apprentissage » (YouGC)

> À copier-coller tel quel dans une nouvelle conversation (Claude ou autre assistant capable de produire des fichiers).
> Il est autonome : l'agent n'a pas besoin d'accéder au code du projet.

---

## 0. Ta mission

Tu es un **ingénieur data / ML senior**. Pour le projet **YouGC**, tu dois produire un travail **complet, rigoureux et téléchargeable** :

1. **un jeu de données CSV synthétique, volumineux et difficile** (section 4) ;
2. **un notebook Google Colab complet** (`YouGC_Team_Matching.ipynb`, section 5) qui charge le CSV (avec une **cellule d'upload**), l'explore avec **toutes les visualisations utiles**, compare **3 modèles** à **deux références** (le tri actuel codé et la formule de score actuelle), décide **s'il faut vraiment entraîner un modèle**, et **exporte le modèle retenu dans un format intégrable** au service IA existant (section 6) ;
3. **le script qui génère le CSV** (`generate_dataset.py`, graine fixe) et un court **README**.

Les deux fichiers principaux (**`.ipynb` et `.csv`, avec une version `.csv.gz`**) doivent être **livrés au téléchargement**. Si tu ne peux pas joindre un fichier de plus de ~100 Mo, livre le **script générateur**, intègre-le au notebook (option « générer le jeu de données dans Colab ») et dis-le clairement.

**Règles de conduite**
- Si une information essentielle manque, pose **au plus 5 questions groupées**, puis travaille.
- **Ne jamais inventer un résultat** : chaque chiffre annoncé vient d'une **exécution réelle**. Exécute le notebook **de bout en bout** (au moins en mode rapide) avant de me le remettre, et corrige jusqu'à ce qu'il tourne **sans erreur**.
- Les données sont **synthétiques** : dis-le partout (nom de fichier, README, notebook) et ne prétends jamais que les scores reflètent le monde réel.
- **Écris-moi d'abord, en une ligne, pour qui tu comprends ce travail** (ici : le propriétaire du projet, qui veut **entraîner et valider hors ligne** des modèles destinés à **remplacer le tri codé**, puis intégrer le meilleur au microservice IA).

---

## 1. Le projet en deux phrases

**YouGC** est une marketplace qui met en relation des **marques** et des **créatifs** (photographes, vidéastes, modèles, maquilleurs…), avec paiement sécurisé par séquestre, chat et livraison de fichiers. Deux produits : des **productions structurées** (équipes de 2 à 8 personnes — le sujet de ce travail) et des **campagnes UGC** (3 à 120 créateurs). Marché de lancement : **la Tunisie** (langues arabe, français, anglais).

## 2. Le matching des équipes AUJOURD'HUI (état réel du code, à reproduire fidèlement)

**Principe à conserver** : on **ne change ni les concepts ni les contraintes**. Les modèles **remplacent seulement le tri et le score** ; les règles dures restent du code.

### 2.1 Entrée : le brief
Une marque remplit un **brief en 5 questions** : type de production, objectif (texte), style (texte), lieu (texte libre), dates (début/fin), palier de budget, **montant du budget**, taille de campagne (S/M/L, pour les campagnes), mode de réservation (`SUGGEST`, `BUILD`, `CURATED`).
- 14 **types de production** (Portrait/Headshot, Fashion Lookbook, Product Photoshoot, Editorial Campaign Shoot, Social Reel, Brand Film, Music Video, Podcast Episode, Video Interview, UGC Video, UGC Photo Pack, Event Coverage, Campaign Production, Multi-channel Campaign).
- Chaque type a des **rôles requis par défaut** (poste × quantité), par ex. : *Fashion Lookbook* = 1 PHOTOGRAPHER + 2 MODEL + 1 MUA + 1 STYLIST ; *Brand Film* = 2 VIDEOGRAPHER + 1 PRODUCER + 1 DA + 1 AUDIO + 1 EDITOR ; *Social Reel* = 1 VIDEOGRAPHER (+ EDITOR optionnel) ; *Portrait* = 1 PHOTOGRAPHER (+ MUA optionnel) ; *UGC Video* = 1 UGC_CREATOR ; *Editorial Campaign Shoot* = 1 PHOTOGRAPHER + 2 MODEL + 1 MUA + 1 STYLIST + 1 DA ; *Event Coverage* = 1 PHOTOGRAPHER (+ VIDEOGRAPHER optionnel). Seuls les rôles **requis** génèrent des postes.
- 19 rôles existent : 11 de production (`PHOTOGRAPHER, VIDEOGRAPHER, MODEL, MUA, STYLIST, DA, AUDIO, EDITOR, PRODUCER, UGC_CREATOR, STUDIO`) et 8 de conseil (`MARKETING_STRATEGIST, COMMUNITY_MANAGER, COPYWRITER, GRAPHIC_DESIGNER, MOTION_DESIGNER, SEO_SPECIALIST, PAID_ADS, PR_INFLUENCE`). **Le dataset couvre les 11 rôles de production** ; les 8 autres sont facultatifs.
- 3 **paliers de budget** : `BUDGET_FRIENDLY`, `STANDARD`, `PREMIUM`. Tarifs de référence par mission (EUR) `[min–max]` : PHOTOGRAPHER 150–350 / 350–700 / 700–1500 ; VIDEOGRAPHER 200–400 / 400–900 / 900–2000 ; MODEL 80–200 / 200–500 / 500–1500 ; MUA 80–150 / 150–300 / 300–600 ; STYLIST 100–200 / 200–400 / 400–900 ; DA 150–300 / 300–600 / 600–1200 ; AUDIO 100–250 / 250–500 / 500–1000 ; EDITOR 100–250 / 250–500 / 500–1100 ; PRODUCER 200–400 / 400–800 / 800–1800 ; UGC_CREATOR 50–150 / 150–400 / 400–1000 ; STUDIO 150–300 / 300–700 / 700–1500. **Unité monétaire normalisée** dans le dataset (la devise réelle du marché tunisien n'est pas encore décidée ; ne pas prétendre « EUR » ni « TND »).
- Tailles de campagne : S (1 000–2 500, 1 photographe + 1 modèle), M (3 500–8 000, 1 photographe + 1 vidéaste + 2 modèles + 1 MUA + 1 styliste), L (10 000–25 000, 2+2+3+2+1+1+1).

### 2.2 Le profil créateur (champs réellement utilisés)
`primaryRole`, `secondaryRoles` (ensemble), `location` (texte libre), `country` (code pays), `budgetTier`, `rateMin`, `rateMax` (fourchette, par mission), `available` (drapeau), `experienceYears`, `verificationStatus` (`PENDING` / `VERIFIED`…), `ratingAvg` (**0 par défaut**, 0–5), `ratingCount`, `tier` (NANO…CELEB, surtout utile pour l'UGC), `turnaroundDays` (délai déclaré, peut être vide), `skills` (ensemble de mots-clés), `languages`, `badges` (`VERIFIED, TOP_CREATOR, FAST_RESPONDER, RELIABLE`), `sectors` (`FASHION, BEAUTY, FOOD, TECH, TRAVEL, SPORT, HEALTH, HOME, AUTOMOTIVE, FINANCE, EDUCATION, ENTERTAINMENT, REAL_ESTATE, NONPROFIT, OTHER`), plus des **périodes d'indisponibilité** (`BLOCKED`) et l'état du **compte de paiement** (versements activés ou non).

### 2.3 Le pipeline de matching actuel (mode SUGGEST, qui est celui qu'on remplace)
Pour **chaque palier** de budget (3 passes) et **chaque rôle distinct** requis :
1. **Filtres durs (restent du code, ne pas les apprendre)** : créateur `VERIFIED`, non supprimé, **rôle principal OU secondaire = rôle demandé**, **`budgetTier` = palier de la passe**, drapeau `available`, **aucune période BLOCKED qui chevauche** les dates du brief, **tarif connu** (`rateMin`, à défaut `rateMax`), **compte de paiement prêt**.
2. **Sélection SQL des candidats** : les **300 premiers par `ratingAvg` décroissant** (puis id). ⚠ **Les créateurs sans note (0) sont donc coupés dès qu'il y a plus de 300 candidats.**
3. **Tri en mémoire (c'est CE tri que les modèles vont remplacer)** : `ratingAvg` décroissant, puis **proximité** décroissante (2 = lieux identiques après trim + minuscules, 1 = l'un contient l'autre, 0 sinon ou si un lieu est vide), puis **tarif croissant**, puis identifiant.
4. **Assemblage budgétaire (reste du code, algorithme exact — à reproduire dans le notebook)** : les postes sont triés par nom de rôle ; pour chaque poste dans l'ordre, on prend **le premier candidat de la liste triée, pas encore choisi, tel que** `total_déjà_engagé + tarif + réserve ≤ budget`, où `réserve` = coût minimal pour pourvoir **tous les postes restants** (pour chaque poste restant, le moins cher des candidats non encore utilisés ; si un poste restant est impossible à pourvoir, ce candidat est écarté). Si un poste ne peut pas être pourvu → **pas d'équipe pour ce palier**. Une personne ne peut occuper qu'un poste.
5. **Score affiché de l'équipe** = moyenne de `RulesScoringService.score` : `0,35·catégorie + 0,25·style + 0,15·audience + 0,15·performance + 0,05·fiabilité + 0,05·historique` avec catégorie = 1,0 (rôle principal) / 0,7 (secondaire) ; **style = 0,5 et audience = 0,5 figés** ; performance = note/5 (0,5 si aucune note) ; fiabilité = constante neutre ; historique = min(1, nbNotes/10). **Ce score n'influence pas le classement** : il est seulement affiché.
6. Au plus **3 équipes** sont proposées (une par palier), enregistrées avec une source `RULES` (l'énumération contient déjà `AI` et `ADMIN`).

**BUILD** : la marque compose elle-même son panier (liste filtrée, choix libre). **CURATED** : un administrateur compose l'équipe. Ces deux modes donnent des **signaux de choix humains** précieux (voir 4.1).

### 2.4 Ce que le tri codé ignore (les modèles devraient l'apprendre)
Adéquation du **secteur** et du **style** avec le brief, **expérience**, **délai de livraison**, **langues**, **badges**, **fiabilité réelle** (retards, refus, révisions), position du tarif dans la fourchette, **ratio tarif/budget du poste**, **démarrage à froid** (un créateur neuf, note 0, est classé dernier), taux d'acceptation de ses invitations. Et le tri par note seule crée un **effet « les mêmes gagnent toujours »**.

### 2.5 Ce qui existe déjà côté service IA (à respecter pour l'export)
Un service **Python FastAPI** (`ai-service/`) est appelé par le backend Java pour les campagnes UGC : lots de 200, cache Redis 1 h, journal des prédictions, **repli automatique sur la formule** en cas de panne ou de modèle absent, interrupteur `ai_enabled` (éteint par défaut). Son environnement ne contient que **`lightgbm`, `numpy`, `joblib`** (**pas scikit-learn**). Il n'a **aucune route pour les équipes de production** : le travail doit livrer tout ce qu'il faut pour en ajouter une (section 6).

---

## 3. Spécification à couvrir (point 24 du cahier des charges)

> **24. Matching par IA** : le matching actuel est « par règles », sans IA, et le service Python est prévu mais non branché. Il faudrait aussi un assistant de brief, des recommandations et la détection de fraude et de contenu.

**Périmètre ici** : le **matching des équipes par modèles appris**. Les trois autres éléments (assistant de brief, recommandations, fraude/contenu) sont **hors notebook**, sauf : quelques **signaux de fraude** dans le jeu de données (4.5) et un paragraphe de conclusion expliquant **comment ce travail les prépare** (le modèle de classement sert aux recommandations ; les signaux de fraude servent à un détecteur d'anomalies).

---

## 4. Le jeu de données (CSV)

### 4.1 Principe : une ligne = un candidat dans une liste classée
Une ligne = **(brief, poste, créateur éligible)**, c'est-à-dire un candidat **qui a passé les filtres durs** pour un **groupe** `group_id = (brief_id, role, budget_tier)`. Le profil du créateur est celui **à la date du brief**. Chaque groupe contient **de 5 à 300 candidats** (médiane ≈ 40, queue longue), pour que le **classement** soit un vrai problème.

**Comment naissent les étiquettes (simule fidèlement le monde réel)**
- Chaque brief est servi par un **mode** (`SUGGEST` ≈ 60 %, `BUILD` ≈ 30 %, `CURATED` ≈ 10 %).
- **BUILD** : la marque voit toute la liste (triée par le tri codé) et choisit avec une **préférence cachée de marque** (goûts de style/secteur/prix), un **biais de position** (les premières lignes sont plus souvent choisies) et du **bruit**.
- **SUGGEST** : la marque ne voit que les équipes construites par le **tri codé + assemblage budgétaire** ; seuls ces candidats peuvent être embauchés (**biais de sélection par la politique actuelle**). Les autres lignes du groupe existent (ils étaient éligibles) mais n'ont **aucun retour**.
- **CURATED** : choix d'un expert, meilleure qualité, moins de bruit.

**Variables d'étiquette (par ligne)**
- `exposed` (le candidat a été **montré** à la marque : 1 en BUILD, 1 uniquement pour les membres d'équipes proposées en SUGGEST, 1 pour le shortlist en CURATED).
- `hired` (embauché).
- Résultats **seulement pour les embauchés** (vides sinon) : `out_invite_accepted`, `out_delivered_on_time`, `out_revision_count`, `out_brand_rating` (1-5), `out_dispute` (0/1), `out_cancelled` (la mission a été annulée → étiquette vide).
- **`match_quality` ∈ [0, 1]** pour les embauchés : `0,30·accepté + 0,25·livré à temps + 0,20·(1 − révisions/5 borné) + 0,25·(note−1)/4`, **0 si refusé, forte pénalité si litige, vide si annulé**.
- **`relevance` ∈ {0,1,2,3,4}** (étiquette de classement) : 0 = non embauché ; 1 = embauché mais refus / litige / échec ; 2 = embauché, qualité faible (`match_quality` < 0,5) ; 3 = bon (0,5-0,8) ; 4 = excellent (≥ 0,8). **Cette étiquette, définie pour toutes les lignes, est la cible principale.**

> **Honnêteté** : en vrai, seuls les embauchés ont un résultat et seuls les exposés ont pu l'être. Le jeu de données doit **reproduire cette limite** (c'est ce qui rend le problème difficile) **et** contenir, pour l'évaluation, un sous-ensemble de groupes **BUILD** où la liste complète a été vue (c'est là qu'on évalue le plus proprement). Ne fournis **aucune colonne « vérité cachée »** (qualité latente) dans le CSV livré ; garde-la seulement dans le générateur pour les diagnostics.

### 4.2 Taille et difficulté (« énorme et difficile »)
- **≥ 500 000 lignes** (≥ 60 colonnes), **≈ 12 000 briefs**, ≈ **25 000 créateurs** qui **reviennent dans plusieurs briefs**, ≈ 60 000 groupes, sur ~23 mois (jan. 2025 → nov. 2026).
- **Relations non linéaires et interactions** (secteur × style ; rôle × expérience ; tarif × budget du poste ; la note compte plus pour les paliers PREMIUM, le prix plus pour BUDGET_FRIENDLY ; proximité décisive pour les événements et les shootings sur site, pas pour les montages).
- **Facteurs latents non observés** (qualité réelle, fiabilité réelle, goût de la marque) révélés seulement par des **indicateurs bruités**.
- **Cible bruitée** et **déséquilibrée** (≈ 1-3 embauchés par groupe sur 40 candidats), **queue lourde** de qualité.
- **Démarrage à froid** : ≈ 25-30 % des candidats sans aucune note (`ratingAvg = 0`, `ratingCount = 0`), dont certains très bons ; ils sont **classés en dernier par le tri actuel**.
- **Biais de sélection et de position** (voir 4.1) → l'évaluation naïve est trompeuse.
- **Dérive dans le temps** : à partir de mi-juillet 2026 (ex. les marques privilégient le prix, les délais raccourcissent, une saison de pic de demande réduit la disponibilité) → **découpage chronologique obligatoire**.
- **Qualité de données dégradée** (à nettoyer dans le notebook) : manquants **non aléatoires** (`turnaroundDays`, `experienceYears` manquent plus souvent chez les débutants), valeurs impossibles (note > 5, tarif négatif, `rateMin > rateMax`), **libellés de lieu incohérents** (`Tunis`, `tunis`, `Tunis, Tunisie`, `تونس`), **doublons exacts** (~0,3 %).
- **Pièges de fuite** : les colonnes `out_*`, `match_quality`, `hired`, `exposed`, `relevance` sont **dans le fichier mais interdites comme variables** ; le notebook doit le démontrer.

### 4.3 Colonnes obligatoires
- **Identifiants / temps** : `row_id`, `group_id`, `brief_id`, `brand_id`, `creator_id`, `brief_date`, `slot_index`.
- **Brief** : `production_type`, `production_category`, `brief_objective` (≈ 8 modalités), `brief_style` (≈ 12 : minimal, luxe, authentique, humoristique…), `brief_location`, `brief_timeline_days`, `brief_lead_time_days` (jours avant le début), `brief_budget_amount`, `brief_budget_tier`, `brief_booking_mode`, `brief_n_slots`, `brief_n_distinct_roles`, `brand_industry` (secteurs ci-dessus), `brand_past_bookings`.
- **Poste** : `slot_role`, `slot_quantity`, `slot_budget_share` (part du budget attendue pour ce rôle), `role_rate_ref_min`, `role_rate_ref_max`.
- **Créateur** : `creator_primary_role`, `creator_is_primary_for_slot` (0/1), `creator_secondary_roles`, `creator_location`, `creator_country`, `creator_tier`, `creator_rate_min`, `creator_rate_max`, `creator_quote` (= `rateMin` sinon `rateMax`), `creator_experience_years`, `creator_rating_avg`, `creator_rating_count`, `creator_turnaround_days`, `creator_languages`, `creator_badges`, `creator_sectors`, `creator_skills_count`, `creator_account_age_days`, `creator_n_past_bookings`, `creator_invite_accept_rate_90d`, `creator_on_time_rate`, `creator_avg_revisions`, `creator_dispute_count`, `creator_response_time_hours`, `creator_portfolio_items`.
- **Paire** : `proximity` (0/1/2, **règle exacte du code**), `rate_to_slot_budget_ratio`, `rate_position_in_tier` (0-1), `sector_match`, `style_match`, `language_match`, `rating_rank_in_group`, `rules_rank_in_group` (**rang donné par le tri codé actuel**, utilisé comme **référence et analyse de biais, jamais comme variable d'entraînement**), `group_size`.
- **Étiquettes (non variables)** : `exposed`, `hired`, `out_*`, `match_quality`, `relevance`.
- **Fraude** : `creator_follower_growth_30d_pct`, `creator_comment_like_ratio`, `creator_duplicate_portfolio_flag` ; ≈ 3-6 % de faux comptes ou profils frauduleux (croissance anormale, ratios bas, portfolio dupliqué), **plus souvent embauchés au démarrage, puis mauvais résultats**.

### 4.4 Réalisme tunisien
Majorité de créateurs et de briefs **tunisiens (~65 %)** (Tunis, Ariana, Ben Arous, Sfax, Sousse, Nabeul, Monastir, Bizerte, Hammamet, Djerba, Gabès, Kairouan…), puis France, Maroc, Algérie, autres. Langues arabe / français / anglais cohérentes avec le pays. Concentration à Tunis (≈ 40 %) → la **proximité** est souvent 2 ou 1 pour les marques tunisoises, ce qui rend le critère discriminant.

### 4.5 Honnêteté
Fichier nommé et décrit comme **SYNTHÉTIQUE** ; README documente le processus générateur et ses **limites** (ne reflète pas des comportements réels).

---

## 5. Le notebook Colab (`YouGC_Team_Matching.ipynb`)

**Contraintes** : français ; s'exécute **de haut en bas sans erreur** sur Colab gratuit (CPU, ≈ 20-30 min ; ≈ 6 min avec `QUICK_MODE = True`) ; compatible pandas 2 et 3 ; graine fixe ; installation automatique des bibliothèques manquantes ; chaque section commence par une cellule Markdown qui explique **pourquoi** ; chaque graphique a un titre, des axes nommés et une phrase de lecture ; **au moins 25 figures** sauvegardées dans `figures/`.

### 5.1 Plan obligatoire
1. **Configuration** : `QUICK_MODE`, `SEED`, `DATA_SOURCE`, versions, thème graphique.
2. **Chargement — cellule d'upload** : (a) fichier présent ; (b) **`files.upload()`** (accepte `.csv` et `.csv.gz`) ; (c) **Google Drive** ; (d) **génération intégrée** (repli). Vérification du schéma et **empreinte SHA-256**.
3. **Dictionnaire des données** : colonne / rôle (identifiant, variable, étiquette, interdite) / description.
4. **Audit qualité** : manquants (et leur caractère non aléatoire), doublons, valeurs impossibles, libellés de lieu incohérents, avec graphiques.
5. **Nettoyage documenté** (journal chiffré) **+ contrôle de parité avec le code** : recalculer `proximity`, `creator_quote` et `rules_rank_in_group` avec les **règles exactes** (2.3) et prouver qu'ils coïncident avec le CSV.
6. **EDA** (au minimum) : taille des groupes ; embauchés par groupe ; entonnoir exposé → embauché → accepté → à l'heure → bien noté ; évolution mensuelle (volume, acceptation, qualité) avec la **date de dérive** ; qualité par rôle / palier / mode / pays (IC) ; distribution de `relevance` ; note vs qualité réelle (**la note prédit-elle bien ?**) ; **démarrage à froid** (embauchés neufs vs expérimentés) ; **biais de position** (taux d'embauche selon le rang du tri codé) ; **biais de sélection** (SUGGEST vs BUILD) ; effet du prix selon le palier ; effet de la proximité selon le type de production ; matrice de corrélations (Spearman) ; **signaux de fraude** ; structure en groupes (candidats par créateur / par brief).
7. **Cadrage, fuite d'information** : variables autorisées / interdites ; **démonstration de la fuite** (un modèle entraîné sur `out_*` ou `match_quality` obtient un NDCG ≈ 1 : « trop beau pour être vrai »).
8. **Découpage chronologique** (≈ 70/15/15 par date, **groupes jamais coupés**, et contrôle qu'aucun brief n'est partagé) ; **dérive (PSI)** apprentissage → test.
9. **Métriques de classement par groupe** : **NDCG@3, NDCG@10, MRR, Hit@1/Hit@3/Hit@10, précision@k**, **Lift@10** ; **métrique d'équipe** (voir 10) ; régression : RMSE/MAE/Spearman de `match_quality` sur les embauchés. **Évalue sur deux ensembles** : tous les groupes, et **les groupes BUILD à liste complète** (plus fiables) ; explique la différence.
10. **Simulation du pipeline réel** : réimplémente en Python le **filtre de candidats + l'assemblage budgétaire de la section 2.3** ; pour chaque brief du test, construis l'équipe (a) avec le **tri codé**, (b) avec chaque **modèle** ; compare **taux de complétion d'équipe**, **coût total**, **qualité moyenne attendue**, **respect du budget**. C'est la mesure qui compte pour le produit.
11. **Références** : (R1) **tri codé** (note ↓, proximité ↓, tarif ↑) ; (R2) **formule `RulesScoringService`** ; (R3) aléatoire. Les modèles doivent les battre **avec un IC > 0**.
12. **Trois modèles, sur deux jeux de variables** :
    - **Ridge / régression logistique ordinale** (linéaire, one-hot) ;
    - **Random Forest** ;
    - **LightGBM** (modèle « spécialiste classement » : **`LGBMRanker` objectif `lambdarank`**, groupes explicites ; en variante **régression** sur `relevance`) ; arrêt anticipé, recherche aléatoire d'hyperparamètres.
    - **Expérience A — « variables disponibles aujourd'hui côté backend »** (champs du profil + brief + paire, **sans** historique enrichi) ; **Expérience B — « variables enrichies »** (taux d'acceptation, fiabilité, révisions, signaux de fraude…) pour **mesurer le gain** d'enrichir le profil.
    - Variables dérivées **au niveau groupe** (rang du tarif, écart à la médiane du groupe, z-score de la note dans le groupe) — **calculées au moment de la prédiction** (le service reçoit toute la liste).
    - Imputation / encodage ajustés **sur l'apprentissage uniquement** ; **un modèle ne doit jamais voir `rules_rank_in_group`**.
13. **Comparaison** : tableau test, **IC à 95 % par bootstrap sur les groupes (et sur les briefs)**, différences appariées vs R1 ; graphiques : barres avec IC, courbes NDCG@k, Hit@k, boîtes par groupe, **par segment** (rôle, palier, mode, démarrage à froid, taille de groupe), **par mois** (dérive), **courbe d'apprentissage**, calibration, comparaison **équipes** (point 10).
14. **Biais de sélection** : analyse du risque de **copier le tri codé** ; expérience de **pondération inverse de la propension** (IPS) ou d'évaluation restreinte aux groupes BUILD ; dis clairement ce que tu peux et ne peux pas conclure.
15. **Interprétation** : importance (gain + permutation), dépendance partielle (note, tarif/budget, proximité, expérience), **ce que le modèle a appris que le tri codé ignore**, équité (pays, langue, **créateurs neufs**), diversité (concentration des embauches sur peu de créateurs).
16. **Décision « faut-il entraîner un modèle ? »** : règle explicite et chiffrée (ex. gain de NDCG@10 et de qualité d'équipe vs R1 avec **borne basse de l'IC > 0**, gain relatif ≥ 3 %, **sans dégrader** la complétion d'équipe ni le respect du budget, ni les créateurs neufs) ; verdict affiché ; si non, recommander de **garder le tri codé**. Puis **réentraînement final** apprentissage + validation, évaluation sur le test intact.
17. **Export** compatible avec le service (section 6) + **test de compatibilité** qui rejoue le chargement du service et les **cas d'or**.
18. **Conclusions et limites** : résumé chiffré généré automatiquement ; limites (données synthétiques, biais, proxy de cible, dérive) ; **plan de passage aux vraies données** (quoi journaliser dans le backend, volumes minimaux, fréquence de réentraînement) ; lien avec les trois autres chantiers du point 24.

### 5.2 Rigueur (non négociable)
Aucune fuite ; groupes jamais coupés ; statistiques calculées sur l'apprentissage ; **aucun résultat inventé** ; pas de GPU, pas de clé d'API ; scores **bornés [0, 1]** à l'export ; toutes les comparaisons sur la **même** découpe.

---

## 6. Export et intégration au microservice

Le modèle retenu doit être **intégrable sans réécriture**. Livre, dans `export/` (+ archive `team_matching_model.zip` avec téléchargement Colab) :

| Fichier | Contenu |
|---|---|
| `model.txt` (ou `lgbm_team_match.joblib`) | **LightGBM** uniquement (le service n'a pas scikit-learn). Si le meilleur modèle n'est pas LightGBM, dis-le et chiffre le coût de perdre (ou ajoute scikit-learn au service : **décision à signaler**). |
| `feature_spec.json` | liste **ordonnée** des variables, type, vocabulaires des catégories (avec valeur « inconnu »), valeurs d'imputation, bornes, **formule exacte de chaque variable dérivée** (y compris celles calculées par groupe), version du jeu de données. |
| `features.py` | **une seule fonction** `build_features(brief: dict, candidates: list[dict]) -> numpy array` utilisée **à l'entraînement ET dans le service** (source unique de vérité, dépend seulement de `numpy`/stdlib). |
| `golden_cases.json` | ≥ 30 cas réels (brief + liste de candidats bruts → scores attendus, tolérance 1e-6) pour un test de **parité** `pytest`. |
| `model_card.json` | métriques réelles, IC, empreinte des données, versions, limites, date, verdict de la règle de décision. |

**Contrat d'API proposé** (à valider, rien n'est codé) : `POST /v1/match/score` avec `{brief, role, candidates[]}` → `{scores[], model_version, fallback}` ; le backend Java **applique toujours les filtres durs et l'assemblage budgétaire**, trie par score décroissant, persiste l'équipe avec la source `AI` ; **repli automatique** sur le tri codé si le service est en panne, si le modèle manque, ou si `ai_enabled` est faux ; journal des prédictions (un nouveau type de journal = changement d'énumération à valider). Tu **n'écris aucun code Java** ; tu fournis seulement le contrat et les artefacts.

**À signaler dans la conclusion** : la requête SQL qui ne garde que les **300 meilleures notes** doit changer (sinon les créateurs neufs ne sont jamais vus par le modèle) ; il faudra **journaliser** (brief, liste montrée, ordre, choix, résultats) pour pouvoir réentraîner sur de vraies données.

---

## 7. Livrables et vérifications finales

1. `YouGC_Team_Matching.ipynb` (propre, prêt à ouvrir dans Colab).
2. `team_matching_dataset.csv` **et** `team_matching_dataset.csv.gz` (+ SHA-256).
3. `generate_dataset.py` (reproductible) et `README.md`.
4. `export/` (section 6) et `team_matching_model.zip`.
5. **Rapport d'exécution** : durée, versions, **tableau final des métriques réellement obtenues**, verdict de la règle de décision, tailles de fichiers, **liste des points faibles constatés**.

Termine par un court récapitulatif de **tes hypothèses** et de **ce que je dois faire ensuite** (téléverser le `.csv.gz` dans Colab, exécuter, lire la section « Décision », puis copier `export/` dans le service).
