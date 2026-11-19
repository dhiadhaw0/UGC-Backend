# Service IA YouGC

Application FastAPI appelée **uniquement par le backend Spring** (jeton partagé obligatoire). Elle expose quatre fonctions ;
si elle est indisponible, le backend se replie sans erreur pour l'utilisateur (formule Java et modèle de texte).

| Endpoint | Rôle | Modèle |
|---|---|---|
| `POST /v1/score` | Brand Fit (0 à 1) et 6 composantes pour jusqu'à 200 créateurs | formule à poids fixes, ou LightGBM si les artefacts existent |
| `POST /v1/brief/generate` | brief structuré d'une campagne | API Claude, sortie JSON imposée par un outil + validée par Pydantic |
| `POST /v1/predict/views` | vues prédites et intervalle ±25 % | `VuesMoy × MultCatégorie × Tendance × IndiceFiabilité` |
| `POST /v1/shortlist/optimize` | choix d'une équipe sous budget, reach cible et plafond par tier | OR-Tools CP-SAT |
| `GET /health` | sonde (publique) | |

## Configuration (variables d'environnement)

| Variable | Rôle |
|---|---|
| `AI_SERVICE_TOKEN` | **obligatoire** : jeton partagé avec le backend (`Authorization: Bearer`). Sans lui, tout répond 503 sauf `/health` |
| `ANTHROPIC_API_KEY` | clé de l'API Claude pour le brief. Absente : `/v1/brief/generate` répond 503 |
| `ANTHROPIC_MODEL` | modèle utilisé pour le brief (défaut `claude-sonnet-5-5`) |
| `MODEL_DIR` | dossier des artefacts du notebook (`meta.joblib`, `lgbm_final.joblib`). Absent ou illisible : formule `formula-v1` |

## Lancer et tester

```bash
pip install -r requirements-dev.txt
python -m pytest -q                      # 56 tests, dont les tests de contrat
uvicorn app.main:app --port 8000          # AI_SERVICE_TOKEN=... uvicorn ...
docker build -t yougc-ai . && docker run -e AI_SERVICE_TOKEN=... -p 8000:8000 yougc-ai
```

Avec le backend : `docker compose --profile ai up -d`, puis `AI_SERVICE_URL=http://localhost:8000` et `AI_SERVICE_TOKEN`
côté Spring, et enfin `ai_enabled = true` dans `platform_settings` (`PUT /api/v1/admin/settings/ai_enabled`).

## Contrat Java/FastAPI

Les fichiers de `../contracts/` sont lus par les tests Python **et** par `AiContractTest` côté Java : le client Java
sérialise exactement ce que ce service attend et la formule de repli Java donne les mêmes scores (au 4ᵉ décimale)
que la formule Python. Modifier un schéma sans mettre à jour ces fichiers casse un des deux côtés.

## Modèle appris

`load_model` charge `meta.joblib` (`{"version": ..., "features": [6 composantes]}`) et `lgbm_final.joblib` (régresseur
LightGBM). Le score est borné à [0, 1] quoi que prédise le modèle ; les composantes affichées restent celles de la
formule (explicables). Sans campagnes réelles, le modèle ne peut être entraîné que sur des données synthétiques :
démarrer avec la formule et activer l'IA après quelques centaines de paires observées (`ai_prediction_logs`).
