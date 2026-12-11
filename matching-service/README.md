# Microservice de matching d'équipes YouGC

Un service = un modèle = un port. Celui-ci classe les créateurs candidats à un poste d'une production (modèle
**LightGBM `lambdarank`**, variante B, 42 variables) et écoute sur le port **8001**. Il est appelé **uniquement par le
backend Spring** (jeton partagé obligatoire). Le service IA des campagnes UGC (`ai-service/`, port 8000) reste séparé.

> ⚠ **Le modèle a été entraîné sur des données SYNTHÉTIQUES** et le verdict du notebook est **« GARDER LE TRI CODÉ »** :
> NDCG@10 0,628 → 0,748 (IC95 de l'écart [+0,105 ; +0,134]), mais la complétion d'équipe est de 96,8 % contre 97,0 %
> pour le tri codé (critère 3 non atteint). `GET /v1/model` renvoie ce verdict et les cinq critères. Ce service ne doit
> donc **pas** remplacer le tri codé sans validation sur de vraies données ; le backend garde le tri codé comme repli.

## Ce qu'il fait et ne fait pas
- **Fait** : à partir du poste (brief) et de la **liste complète** des candidats déjà filtrés, renvoie un score dans [0, 1]
  et un rang par candidat. Certaines variables dépendent de la liste (rang du tarif, z-score de la note) : il faut donc
  envoyer tous les candidats du groupe en un seul appel.
- **Ne fait pas** : filtres durs (vérifié, disponible, palier, compte de paiement) et assemblage budgétaire restent dans le
  backend (`MatchingService`, `TeamBuilderService`). Aucun accès base de données.
- **Panne ou modèle absent** : `/v1/match/score` répond **503** ; c'est au backend de se replier sur son tri codé. Le service
  ne fabrique jamais un faux score.

## Endpoints
| Endpoint | Rôle |
|---|---|
| `GET /health` | sonde publique : `{status, modelLoaded, model}` |
| `GET /v1/model` | version, variante, verdict du notebook, critères de décision, limites (jeton requis) |
| `POST /v1/match/score` | `{brief, candidates[]}` → `{modelVersion, scores[{id, score, rank}]}` (jeton requis, 1 à 500 candidats) |

JSON en camelCase (le snake_case des noms du notebook est aussi accepté). Tous les champs de profil sont facultatifs : un
champ absent est imputé avec la valeur d'apprentissage. Les clés attendues sont celles de `app/features.py`
(`BRIEF_KEYS`, `CANDIDATE_KEYS`) ; `brief` décrit **un poste** (`slotRole`, `slotBudgetAmount` = budget de ce poste, bornes de
tarif du rôle…). Exemple complet : `tests/data/golden_cases.json`.

```bash
curl -X POST localhost:8001/v1/match/score -H "Authorization: Bearer $MATCHING_SERVICE_TOKEN" \
  -H 'content-type: application/json' -d '{"brief":{"slotRole":"PHOTOGRAPHER","slotBudgetAmount":800,
  "roleRateRefMin":350,"roleRateRefMax":700,"briefLocation":"Tunis"},
  "candidates":[{"id":"a","creatorQuote":400,"creatorRatingAvg":4.5,"creatorRatingCount":12},{"id":"b"}]}'
```

## Configuration
| Variable | Rôle |
|---|---|
| `MATCHING_SERVICE_TOKEN` | **obligatoire** : jeton partagé avec le backend. Absent : tout répond 503 sauf `/health` |
| `MODEL_DIR` | dossier des artefacts (défaut : `artifacts/team_matching_model`, `/srv/artifacts/team_matching_model` dans l'image) |
| `MAX_CANDIDATES` | candidats maximum par appel (défaut 500) |

## Lancer et tester
```bash
pip install -r requirements-dev.txt
python -m pytest -q                                  # 23 tests, dont la parité avec le notebook (écart <= 1e-6)
MATCHING_SERVICE_TOKEN=... uvicorn app.main:app --port 8001
docker compose --profile ai up -d matching-service   # depuis la racine du dépôt
```

## Artefacts (`artifacts/team_matching_model/`, issus du notebook `YouGC_Team_Matching`)
`model.txt` (LightGBM) · `feature_spec.json` (variables, vocabulaires, imputations, bornes) · `model_card.json` (métriques,
verdict, limites). `app/features.py` est la **source unique** du calcul des variables, copiée telle quelle du notebook :
ne pas la modifier à la main (sinon l'écart avec l'entraînement ne serait plus détecté ; le test de parité le détecte).
Pour changer de modèle : remplacer les trois fichiers et `features.py`, `tests/data/golden_cases.json`, relancer les tests.

## Pas encore fait (décisions à valider)
Client Java, interrupteur `ai_enabled` pour les équipes, source `AI` dans `persistTeam`, journalisation (brief, liste montrée,
choix, résultats) et changement de la requête qui garde les 300 meilleures notes (les créateurs neufs ne sont jamais vus).
