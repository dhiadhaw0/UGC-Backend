# Microservice de matching d'équipes YouGC (FastAPI + LightGBM). Construire depuis matching-service/ :
#   docker build -t yougc-matching .
FROM python:3.12-slim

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

RUN useradd --system --uid 10001 yougc
USER yougc

# MATCHING_SERVICE_TOKEN (obligatoire), MODEL_DIR (défaut ci-dessous) : variables d'environnement
ENV MODEL_DIR=/srv/artifacts/team_matching_model
EXPOSE 8001
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://localhost:8001/health', timeout=2)"
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8001"]
