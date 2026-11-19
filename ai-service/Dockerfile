# Service IA YouGC (FastAPI). Construire depuis le dossier ai-service/ : docker build -t yougc-ai .
FROM python:3.12-slim AS base

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

# libgomp : requis par LightGBM
RUN apt-get update && apt-get install -y --no-install-recommends libgomp1 && rm -rf /var/lib/apt/lists/*

WORKDIR /srv
COPY requirements.txt .
RUN pip install -r requirements.txt

COPY app ./app
COPY artifacts ./artifacts

# Utilisateur sans privilèges
RUN useradd --system --uid 10001 yougc
USER yougc

# AI_SERVICE_TOKEN (obligatoire), ANTHROPIC_API_KEY (brief), MODEL_DIR (ex. /srv/artifacts/brand_fit_model) : variables d'environnement
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://localhost:8000/health', timeout=2)"
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
