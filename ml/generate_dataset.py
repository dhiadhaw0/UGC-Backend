"""Générateur du jeu de données SYNTHÉTIQUE « YouGC Brand Fit ».

Chaque ligne = un couple (campagne UGC, créateur proposé) avec :
  * le contexte de la campagne et le profil du créateur TELS QU'ILS ÉTAIENT à la date de la campagne ;
  * les 6 composantes du Brand Fit calculées EXACTEMENT comme le service IA (ai-service/app/scoring.py) ;
  * les résultats observés après la campagne (accepté ? livré à temps ? vues réelles / prévues ? note de la marque ?) ;
  * le label ``fit_score`` ∈ [0, 1] déduit de ces résultats (spec §9 : « accepté/refusé, livré à temps, vues réelles
    vs prédites, note de la marque »).

⚠️ DONNÉES SIMULÉES. Aucune vraie campagne n'existe encore : les métriques obtenues sur ce jeu mesurent la capacité à
retrouver le processus simulé ci-dessous, PAS la performance en production. Voir la section « Limites » du notebook.

Ce qui rend le jeu difficile (volontairement) :
  * grand volume (centaines de milliers de lignes), créateurs et campagnes qui se répètent (structure en groupes) ;
  * label bruité, à pic en zéro (refus) et à queue lourde (contenus viraux) ;
  * relations non linéaires et interactions (synergie catégorie × ton, poids qui dépendent de l'objectif) ;
  * facteurs latents non observés (qualité, fiabilité réelle, faux abonnés) seulement révélés par des proxys bruités ;
  * démarrage à froid (créateurs sans historique), valeurs manquantes non aléatoires, valeurs aberrantes, doublons,
    libellés incohérents (« tn », « Tunisie »…) ;
  * dérive dans le temps (changement de comportement à partir de mi-2026) : un découpage chronologique est nécessaire ;
  * pièges de fuite d'information (les colonnes ``out_*`` ne doivent jamais servir de variables explicatives).

Usage : python generate_dataset.py --rows 400000 --seed 42 --out data/brand_fit_dataset.csv
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
import pandas as pd

GENERATOR_VERSION = "2026-12-brand-fit-v1"
START_DATE = pd.Timestamp("2025-01-01")
N_DAYS = 690  # 2025-01-01 -> 2026-11-21
DRIFT_DAY = 560  # ~ 2026-07-14 : changement d'algorithme / de comportement

NICHES = ["beauty", "skincare", "fashion", "luxury", "health", "fitness", "sports", "food", "cooking", "tech", "gaming",
          "business", "finance", "education", "home", "diy", "parenting", "pets", "eco", "music", "entertainment",
          "photography", "books", "travel", "automotive"]
NICHE_GROUP = {"beauty": 0, "skincare": 0, "fashion": 0, "luxury": 0, "health": 1, "fitness": 1, "sports": 1, "food": 2,
               "cooking": 2, "tech": 3, "gaming": 3, "business": 3, "finance": 3, "education": 3, "home": 4, "diy": 4,
               "parenting": 4, "pets": 4, "eco": 4, "music": 5, "entertainment": 5, "photography": 5, "books": 5,
               "travel": 5, "automotive": 5}
NICHE_POP = np.array([8, 5, 9, 2, 4, 6, 4, 7, 4, 6, 5, 3, 2, 3, 4, 2, 3, 2, 2, 3, 5, 3, 1, 5, 2], dtype=float)
TONES = ["authentic", "humorous", "luxury", "educational", "energetic", "minimalist", "emotional", "bold", "friendly",
         "expert"]
TONE_GROUP = {"authentic": 0, "friendly": 0, "emotional": 0, "humorous": 1, "energetic": 1, "bold": 1, "luxury": 2,
              "minimalist": 2, "expert": 2, "educational": 2}
COUNTRIES = ["TN", "FR", "MA", "DZ", "EG", "SA", "AE", "TR", "BE", "CA", "IT", "DE"]
TARGET_COUNTRY_P = np.array([.50, .15, .08, .07, .05, .05, .04, .02, .01, .01, .01, .01])
CREATOR_COUNTRY_P = np.array([.50, .12, .08, .07, .05, .05, .04, .03, .02, .02, .01, .01])
NEIGHBORS = {"TN": ["FR", "DZ", "IT"], "FR": ["TN", "MA", "BE"], "MA": ["FR", "DZ", "BE"], "DZ": ["FR", "TN", "MA"],
             "EG": ["SA", "AE", "TR"], "SA": ["AE", "EG", "TR"], "AE": ["SA", "EG", "TR"], "TR": ["DE", "FR", "AE"],
             "BE": ["FR", "DE", "CA"], "CA": ["FR", "BE", "IT"], "IT": ["FR", "DE", "TN"], "DE": ["TR", "FR", "IT"]}
LANG_BY_COUNTRY = {"TN": [.50, .38, .12], "FR": [.00, .93, .07], "MA": [.45, .50, .05], "DZ": [.55, .43, .02],
                   "EG": [.90, .00, .10], "SA": [.90, .00, .10], "AE": [.50, .00, .50], "TR": [.10, .00, .90],
                   "BE": [.00, .70, .30], "CA": [.00, .55, .45], "IT": [.00, .05, .95], "DE": [.00, .05, .95]}
LANGS = ["ar", "fr", "en"]
OBJECTIVES = ["AWARENESS", "UGC_CREATION", "CONVERSIONS", "EVENT", "PRODUCT_SEEDING"]
OBJECTIVE_P = [.22, .30, .25, .08, .15]
PLATFORMS = ["TIKTOK", "INSTAGRAM", "YOUTUBE"]
TIERS = ["NANO", "MICRO", "MID", "MACRO", "CELEB"]
TIER_PRICE = np.array([40.0, 110.0, 500.0, 1800.0, 6000.0])  # prix demandé typique (unités monétaires normalisées)
TIER_VIEWS = np.array([4_000.0, 35_000.0, 250_000.0, 700_000.0, 2_500_000.0])
AGE_GROUPS = ["13-17", "18-24", "25-34", "35-44", "45+"]

# poids du processus générateur selon l'objectif : syn(ergie), aud(ience), perf, rel(iabilité), reach
OBJ_WEIGHTS = {
    "AWARENESS": dict(syn=0.6, aud=1.0, perf=0.5, rel=0.6, reach=0.55),
    "UGC_CREATION": dict(syn=1.2, aud=0.5, perf=0.6, rel=0.9, reach=0.10),
    "CONVERSIONS": dict(syn=0.8, aud=1.1, perf=1.2, rel=0.7, reach=0.25),
    "EVENT": dict(syn=0.7, aud=1.2, perf=0.4, rel=1.0, reach=0.20),
    "PRODUCT_SEEDING": dict(syn=1.0, aud=0.6, perf=0.5, rel=1.1, reach=0.10),
}
# après la dérive : les conversions dépendent plus de l'audience et moins de l'engagement brut
OBJ_WEIGHTS_AFTER_DRIFT = {**OBJ_WEIGHTS, "CONVERSIONS": dict(syn=0.8, aud=1.45, perf=0.85, rel=0.7, reach=0.25)}


def sigmoid(x):
    return 1.0 / (1.0 + np.exp(-x))


def similarity_matrices():
    n = len(NICHES)
    s = np.full((n, n), 0.18)
    for i, a in enumerate(NICHES):
        for j, b in enumerate(NICHES):
            if i == j:
                s[i, j] = 1.0
            elif NICHE_GROUP[a] == NICHE_GROUP[b]:
                s[i, j] = 0.58
    for a, b, v in [("beauty", "skincare", 0.85), ("fashion", "luxury", 0.7), ("fashion", "beauty", 0.72),
                    ("food", "cooking", 0.88), ("fitness", "sports", 0.75), ("fitness", "health", 0.7),
                    ("fitness", "food", 0.35), ("travel", "photography", 0.45), ("tech", "gaming", 0.7),
                    ("business", "finance", 0.72), ("home", "diy", 0.75), ("parenting", "home", 0.5),
                    ("music", "entertainment", 0.7), ("health", "skincare", 0.4), ("eco", "home", 0.45)]:
        i, j = NICHES.index(a), NICHES.index(b)
        s[i, j] = s[j, i] = v
    t = np.full((len(TONES), len(TONES)), 0.15)
    for i, a in enumerate(TONES):
        for j, b in enumerate(TONES):
            if i == j:
                t[i, j] = 1.0
            elif TONE_GROUP[a] == TONE_GROUP[b]:
                t[i, j] = 0.55
    for a, b, v in [("educational", "expert", 0.75), ("luxury", "minimalist", 0.6), ("authentic", "humorous", 0.35)]:
        i, j = TONES.index(a), TONES.index(b)
        t[i, j] = t[j, i] = v
    return s, t


def tier_index(avg_views):
    return np.select([avg_views < 10_000, avg_views < 100_000, avg_views < 500_000, avg_views < 1_000_000], [0, 1, 2, 3], 4)


def make_creators(rng, n):
    country_idx = rng.choice(len(COUNTRIES), n, p=CREATOR_COUNTRY_P)
    platform_idx = rng.choice(3, n, p=[.42, .40, .18])
    avg_views = np.clip(rng.lognormal(math.log(11_000), 1.6, n), 300, 12_000_000)
    view_rate = np.exp(rng.normal(np.log(np.array([0.30, 0.12, 0.08]))[platform_idx], 0.5))
    followers = np.clip(avg_views / view_rate, 500, 80_000_000)
    tier = tier_index(avg_views)
    q = rng.normal(0, 1, n)  # qualité latente (jamais exportée)
    r_lat = 0.35 * q + np.sqrt(1 - 0.35 ** 2) * rng.normal(0, 1, n)  # fiabilité réelle latente
    a_lat = rng.normal(0, 1, n)  # propension latente à accepter
    fake = rng.random(n) < (0.03 + 0.03 * (tier >= 2))
    base_eng = np.array([0.055, 0.035, 0.030])[platform_idx] * (followers / 1e4) ** -0.10
    z_e = rng.normal(0, 1, n)
    eng = base_eng * np.exp(0.45 * z_e + 0.15 * q) * np.where(fake, 0.45, 1.0)
    eng = np.clip(eng, 0.003, 0.30)
    perf = np.clip(52 + 15 * z_e + 9 * q + 6 * rng.normal(0, 1, n) + 3 * np.log10(avg_views / 1e4) - 18 * fake, 0, 100)
    # niches : une principale (population inégale) + 0 à 2 secondaires voisines
    p = NICHE_POP / NICHE_POP.sum()
    n1 = rng.choice(len(NICHES), n, p=p)
    s, _ = similarity_matrices()
    n2 = np.full(n, -1)
    n3 = np.full(n, -1)
    has2 = rng.random(n) < 0.55
    has3 = has2 & (rng.random(n) < 0.35)
    for idx in np.flatnonzero(has2 | has3):
        w = s[n1[idx]] ** 3
        w[n1[idx]] = 0
        w = w / w.sum()
        picks = rng.choice(len(NICHES), 2, replace=False, p=w)
        if has2[idx]:
            n2[idx] = picks[0]
        if has3[idx]:
            n3[idx] = picks[1]
    no_cat = rng.random(n) < 0.015
    # tons : 1 à 3 étiquettes liées à la niche
    t1 = (n1 * 7 + rng.integers(0, 4, n)) % len(TONES)
    t2 = np.where(rng.random(n) < 0.5, rng.integers(0, len(TONES), n), -1)
    t3 = np.where((t2 >= 0) & (rng.random(n) < 0.3), rng.integers(0, len(TONES), n), -1)
    no_tone = rng.random(n) < 0.08
    # audience : pays d'origine + 2 pays voisins ; 10 % sans donnée d'audience
    home = np.clip(np.where(fake, rng.beta(3, 4, n), rng.beta(7, 2.2, n)), 0.1, 0.99)
    s2 = (1 - home) * rng.beta(2, 1.5, n)
    s3 = 1 - home - s2
    nb = np.array([NEIGHBORS[COUNTRIES[c]] for c in country_idx])
    pick = rng.integers(0, 3, n)
    c2 = nb[np.arange(n), pick]
    c3 = nb[np.arange(n), (pick + 1) % 3]
    no_aud = rng.random(n) < 0.10
    age_center = rng.choice(5, n, p=[.08, .34, .30, .18, .10])
    langs = np.empty(n, dtype=int)
    for ci, cname in enumerate(COUNTRIES):
        m = country_idx == ci
        langs[m] = rng.choice(3, m.sum(), p=LANG_BY_COUNTRY[cname])
    ask = TIER_PRICE[tier] * np.exp(rng.normal(0, 0.30, n))
    gifted_p = np.array([.75, .55, .25, .10, .02])[tier]
    rate = rng.gamma(0.6, 1.0, n) * np.array([1.4, 1.0, 0.7, 0.5, 0.3])[tier]  # campagnes terminées / mois
    join_day = rng.integers(-540, N_DAYS - 20, n)
    return {
        "country": country_idx, "platform": platform_idx, "avg_views": avg_views, "followers": followers, "tier": tier,
        "q": q, "r_lat": r_lat, "a_lat": a_lat, "fake": fake, "eng": eng, "z_e": z_e, "base_eng": base_eng, "perf": perf,
        "n1": n1, "n2": n2, "n3": n3, "no_cat": no_cat, "t1": t1, "t2": t2, "t3": t3, "no_tone": no_tone,
        "home": home, "s2": s2, "s3": s3, "c2": c2, "c3": c3, "no_aud": no_aud, "age_center": age_center,
        "lang": langs, "ask": ask, "gifted": rng.random(n) < gifted_p, "paid": rng.random(n) < np.where(tier == 0, .8, .92),
        "rate": rate, "join_day": join_day,
        "account_age0": np.clip(rng.gamma(2.2, 14, n), 1, 120),
        "posting": np.clip(rng.gamma(2.5, 1.6, n), 0.2, 21),
        "growth": np.where(fake, np.clip(rng.lognormal(math.log(22), 0.5, n), 4, 150), np.clip(rng.lognormal(math.log(2.2), 0.7, n), 0.1, 30)),
        "clr": np.clip(np.where(fake, rng.beta(1.2, 60, n), rng.beta(3, 60, n)), 0.0005, 0.3),
        "resp": np.clip(rng.lognormal(math.log(6) - 0.25 * 0, 0.8, n) * np.exp(-0.2 * rng.normal(0, 1, n)), 0.3, 200),
        "deliv": np.clip(rng.gamma(6, 1.0, n) - 0.0, 1, 40),
    }


def make_campaigns(rng, n_rows):
    sizes, total = [], 0
    while total < n_rows:
        n = int(np.clip(round(rng.lognormal(math.log(42), 0.65)), 12, 120))
        sizes.append(n)
        total += n
    sizes[-1] -= total - n_rows
    sizes = [s for s in sizes if s > 0]
    k = len(sizes)
    n_brands = max(200, k // 3)
    brand_home = rng.choice(len(NICHES), n_brands, p=NICHE_POP / NICHE_POP.sum())
    brand_country = rng.choice(len(COUNTRIES), n_brands, p=TARGET_COUNTRY_P)
    brand_id = rng.integers(0, n_brands, k)
    month_w = np.ones(N_DAYS)
    for d in range(N_DAYS):
        m = (START_DATE + pd.Timedelta(days=d)).month
        month_w[d] = 1.0 + 0.35 * (m in (11, 12, 5)) + 0.0004 * d  # pics saisonniers + croissance de la plateforme
    day = rng.choice(N_DAYS, k, p=month_w / month_w.sum())
    s, _ = similarity_matrices()
    home = brand_home[brand_id]
    r = rng.random(k)
    niche = np.where(r < 0.65, home, np.where(r < 0.90, [rng.choice(np.flatnonzero(np.array([NICHE_GROUP[x] for x in NICHES]) == NICHE_GROUP[NICHES[h]])) for h in home], rng.choice(len(NICHES), k)))
    tone = rng.integers(0, len(TONES), k)
    # les marques de luxe / tech gardent leur ton
    tone = np.where(np.isin(niche, [NICHES.index("luxury")]), TONES.index("luxury"), tone)
    target_country = np.where(rng.random(k) < 0.7, brand_country[brand_id], rng.choice(len(COUNTRIES), k, p=TARGET_COUNTRY_P))
    objective = rng.choice(5, k, p=OBJECTIVE_P)
    platform = rng.choice(3, k, p=[.50, .38, .12])
    target_tier = rng.choice(5, k, p=[.30, .40, .20, .07, .03])
    offer = TIER_PRICE[target_tier] * np.exp(rng.normal(0, 0.30, k))
    n_target = np.clip(np.round(np.array(sizes) * rng.uniform(0.25, 0.6, k)), 3, 120).astype(int)
    lang = np.array([rng.choice(3, p=LANG_BY_COUNTRY[COUNTRIES[c]]) for c in target_country])
    age_t = rng.choice(5, k, p=[.07, .33, .33, .19, .08])
    return {"sizes": np.array(sizes), "brand_id": brand_id, "day": day, "niche": niche, "tone": tone,
            "target_country": target_country, "objective": objective, "platform": platform, "target_tier": target_tier,
            "offer": offer, "n_target": n_target, "lang": lang, "age_t": age_t, "industry_group": np.array([NICHE_GROUP[NICHES[h]] for h in home])}


def sample_pairs(rng, cr, ca):
    """Choisit les créateurs proposés pour chaque campagne (shortlist biaisée vers les créateurs pertinents)."""
    s, _ = similarity_matrices()
    n_cr = len(cr["country"])
    by_country = {c: np.flatnonzero(cr["country"] == c) for c in range(len(COUNTRIES))}
    camp_idx, creator_idx = [], []
    for c in range(len(ca["sizes"])):
        n = int(ca["sizes"][c])
        active = cr["join_day"] <= ca["day"][c]
        same = by_country[ca["target_country"][c]]
        same = same[active[same]]
        m_same = min(len(same), int(n * 2.6))
        pool = [rng.choice(same, m_same, replace=False)] if m_same else []
        m_other = int(n * 1.6)
        others = np.flatnonzero(active)
        pool.append(rng.choice(others, min(m_other, len(others)), replace=False))
        pool = np.unique(np.concatenate(pool))
        aff = np.maximum.reduce([
            s[ca["niche"][c], cr["n1"][pool]],
            0.6 * np.where(cr["n2"][pool] >= 0, s[ca["niche"][c], np.maximum(cr["n2"][pool], 0)], 0.0),
            0.6 * np.where(cr["n3"][pool] >= 0, s[ca["niche"][c], np.maximum(cr["n3"][pool], 0)], 0.0)])
        score = 1.6 * aff + 0.5 * (cr["platform"][pool] == ca["platform"][c]) + 0.4 * (cr["country"][pool] == ca["target_country"][c]) + rng.gumbel(0, 1, len(pool))
        take = pool[np.argsort(-score)[:min(n, len(pool))]]
        camp_idx.append(np.full(len(take), c))
        creator_idx.append(take)
    return np.concatenate(camp_idx), np.concatenate(creator_idx)


def generate(n_rows: int = 400_000, seed: int = 42) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    n_creators = max(5_000, int(n_rows / 5.5))
    cr = make_creators(rng, n_creators)
    ca = make_campaigns(rng, n_rows)
    ci, ki = sample_pairs(rng, cr, ca)  # ci = campagne, ki = créateur
    n = len(ci)
    s, t = similarity_matrices()
    day = ca["day"][ci]
    after = day >= DRIFT_DAY

    # ---- historique du créateur À LA DATE de la campagne -------------------------------------------------
    months_active = np.maximum(0.0, (day - cr["join_day"][ki]) / 30.0)
    k_done = rng.poisson(cr["rate"][ki] * months_active)
    q = cr["q"][ki]
    r_lat = cr["r_lat"][ki]
    rating_avg = np.where(k_done > 0, np.clip(3.4 + 0.55 * q + rng.normal(0, 0.8, n) / np.sqrt(np.maximum(k_done, 1)), 1, 5), 0.0)
    late = rng.binomial(k_done, sigmoid(-1.9 - 0.9 * r_lat))
    offers_seen = k_done + rng.poisson(0.5 * k_done)
    declines = rng.binomial(offers_seen, sigmoid(-1.7 - 0.5 * cr["a_lat"][ki]))
    reliability = np.clip(100 - 10 * late - 5 * declines, 0, 100)
    account_age = cr["account_age0"][ki] + np.maximum(day - cr["join_day"][ki], 0) / 30.0

    # ---- engagement avec dérive TikTok -----------------------------------------------------------------
    platform_c = cr["platform"][ki]
    eng = cr["eng"][ki] * np.where(after & (platform_c == 0), 1.15, 1.0)
    eng = np.clip(eng, 0.003, 0.30)
    avg_views = cr["avg_views"][ki]
    tier = cr["tier"][ki]

    # ---- affinités vraies (non observées telles quelles) -----------------------------------------------
    niche_c = ca["niche"][ci]
    cat_aff = np.maximum.reduce([
        s[niche_c, cr["n1"][ki]],
        0.6 * np.where(cr["n2"][ki] >= 0, s[niche_c, np.maximum(cr["n2"][ki], 0)], 0.0),
        0.6 * np.where(cr["n3"][ki] >= 0, s[niche_c, np.maximum(cr["n3"][ki], 0)], 0.0)])
    tone_c = ca["tone"][ci]
    tone_aff = np.maximum.reduce([
        t[tone_c, cr["t1"][ki]],
        np.where(cr["t2"][ki] >= 0, t[tone_c, np.maximum(cr["t2"][ki], 0)], 0.0),
        np.where(cr["t3"][ki] >= 0, t[tone_c, np.maximum(cr["t3"][ki], 0)], 0.0)])
    target_c = ca["target_country"][ci]
    share = (np.where(cr["country"][ki] == target_c, cr["home"][ki], 0.0)
             + np.where(cr["c2"][ki] == np.array(COUNTRIES)[target_c], cr["s2"][ki], 0.0)
             + np.where(cr["c3"][ki] == np.array(COUNTRIES)[target_c], cr["s3"][ki], 0.0))
    share = np.clip(share, 0, 1)
    age_gap = np.abs(cr["age_center"][ki] - ca["age_t"][ci])
    age_match = np.clip(np.exp(-0.5 * age_gap ** 2 / 0.8) + rng.normal(0, 0.05, n), 0, 1)
    lang_match = (cr["lang"][ki] == ca["lang"][ci]).astype(float)
    platform_match = (platform_c == ca["platform"][ci]).astype(float)
    country_match = (cr["country"][ki] == target_c).astype(float)
    tier_gap = np.abs(tier - ca["target_tier"][ci])
    fake = cr["fake"][ki]
    price_ratio = ca["offer"][ci] / cr["ask"][ki]

    # ---- composantes du service IA (identiques à ai-service/app/scoring.py) ------------------------------
    comp_category = np.where(cr["no_cat"][ki], 0.5, np.where((cr["n1"][ki] == niche_c) | (cr["n2"][ki] == niche_c) | (cr["n3"][ki] == niche_c), 1.0, 0.3))
    style_hit = (cr["t1"][ki] == tone_c) | (cr["t2"][ki] == tone_c) | (cr["t3"][ki] == tone_c)
    comp_style = np.where(cr["no_tone"][ki], 0.5, np.where(style_hit, 1.0, 0.2))
    comp_audience = np.where(cr["no_aud"][ki], 0.5, np.minimum(1.0, share))
    comp_performance = 0.5 * np.clip(cr["perf"][ki] / 100.0, 0, 1) + 0.5 * np.clip(eng / 0.10, 0, 1)
    comp_reliability = np.clip(reliability / 100.0, 0, 1)
    comp_history = np.minimum(1.0, k_done / 10.0)

    # ---- processus générateur du « vrai » ajustement ----------------------------------------------------
    syn = cat_aff ** 1.4 * (0.55 + 0.45 * tone_aff)
    aud = share * (0.4 + 0.6 * age_match)
    exp_eng = cr["base_eng"][ki] * np.where(after & (platform_c == 0), 1.15, 1.0)
    eng_rel = np.clip(np.log(eng / exp_eng) / 0.6, -2.5, 2.5)
    rel_true = sigmoid(1.2 * r_lat)
    obj = np.array(OBJECTIVES)[ca["objective"][ci]]
    w = {k: np.empty(n) for k in ("syn", "aud", "perf", "rel", "reach")}
    for name in OBJECTIVES:
        m = obj == name
        for key in w:
            w[key][m] = np.where(after[m], OBJ_WEIGHTS_AFTER_DRIFT[name][key], OBJ_WEIGHTS[name][key])
    reach_term = np.clip(np.log10(avg_views + 1) - 4.0, -1.0, 2.0)
    u =(w["syn"] * syn * 4.0 + w["aud"] * aud * 3.0 + w["perf"] * eng_rel * 0.8 + w["rel"] * (rel_true - 0.5) * 2.5
         + w["reach"] * reach_term + 0.55 * q + 0.35 * lang_match + 0.25 * platform_match + 0.15 * country_match
         - 0.55 * tier_gap - 1.4 * fake + rng.normal(0, 0.38, n))
    u0 = np.median(u)
    fit_prob = sigmoid(1.3 * (u - u0))

    # ---- résultats observés -----------------------------------------------------------------------------
    busy = rng.random(n) < 0.08
    gifted_ok = cr["gifted"][ki]
    seeding = ca["objective"][ci] == 4
    acc_logit = (1.15 + 1.6 * np.clip(np.log(price_ratio), -1.5, 1.5) + 1.0 * cat_aff - 0.5 + 0.6 * cr["a_lat"][ki]
                 + np.where(seeding, np.where(gifted_ok, 0.6, -0.9), 0.0) - 2.4 * busy + 1.5 * (fit_prob - 0.5))
    accepted = rng.random(n) < sigmoid(acc_logit)
    ontime = accepted & (rng.random(n) < sigmoid(1.8 + 1.1 * r_lat - 0.04 * (cr["deliv"][ki] - 6)))
    cold = (k_done == 0).astype(float)
    sigma = 0.35 + 0.25 * (platform_c == 0) + 0.2 * cold
    views_ratio = np.exp(-0.25 + 1.3 * (fit_prob - 0.5) + 0.12 * q + sigma * rng.normal(0, 1, n))
    viral = rng.random(n) < 0.02
    views_ratio = np.where(viral, views_ratio * np.exp(rng.normal(1.6, 0.5, n)), views_ratio)
    views_score = np.clip(views_ratio, 0, 1.5) / 1.5
    rating_latent = 1 + 4 * sigmoid(2.0 * (fit_prob - 0.5) + 0.5 * (ontime - 0.5) + 0.45 * rng.normal(0, 1, n))
    rating = np.clip(np.round(rating_latent), 1, 5)
    rating_missing = rng.random(n) < 0.12
    rating_score = np.where(rating_missing, views_score, (rating - 1) / 4.0)
    fit_score = np.where(accepted, 0.30 + 0.20 * ontime + 0.25 * views_score + 0.25 * rating_score, 0.0)
    cancelled = rng.random(n) < 0.03  # campagne annulée : pas de résultat exploitable

    # ---- tableau final -----------------------------------------------------------------------------------
    cat_str = np.array(["|".join(sorted({NICHES[i] for i in (a, b, c) if i >= 0})) for a, b, c in zip(cr["n1"], cr["n2"], cr["n3"])])
    cat_str = np.where(cr["no_cat"], "", cat_str)
    tone_str = np.array(["|".join(sorted({TONES[i] for i in (a, b, c) if i >= 0})) for a, b, c in zip(cr["t1"], cr["t2"], cr["t3"])])
    tone_str = np.where(cr["no_tone"], "", tone_str)
    date = START_DATE + pd.to_timedelta(day, unit="D")
    df = pd.DataFrame({
        "row_id": np.arange(n),
        "campaign_id": ci,
        "brand_id": ca["brand_id"][ci],
        "creator_id": ki,
        "campaign_date": date.strftime("%Y-%m-%d"),
        "brand_industry_group": ca["industry_group"][ci],
        "campaign_objective": obj,
        "campaign_niche": np.array(NICHES)[niche_c],
        "campaign_tone": np.array(TONES)[tone_c],
        "campaign_platform": np.array(PLATFORMS)[ca["platform"][ci]],
        "campaign_target_country": np.array(COUNTRIES)[target_c],
        "campaign_language": np.array(LANGS)[ca["lang"][ci]],
        "campaign_target_age_group": np.array(AGE_GROUPS)[ca["age_t"][ci]],
        "campaign_target_tier": np.array(TIERS)[ca["target_tier"][ci]],
        "campaign_budget_total": (ca["offer"][ci] * ca["n_target"][ci]).round(1),
        "campaign_n_creators_target": ca["n_target"][ci],
        "creator_country": np.array(COUNTRIES)[cr["country"][ki]],
        "creator_primary_platform": np.array(PLATFORMS)[platform_c],
        "creator_language": np.array(LANGS)[cr["lang"][ki]],
        "creator_tier": np.array(TIERS)[tier],
        "creator_followers": cr["followers"][ki].round(0),
        "creator_avg_views": avg_views.round(0),
        "creator_engagement_rate": eng.round(4),
        "creator_posting_freq_week": cr["posting"][ki].round(2),
        "creator_account_age_months": account_age.round(1),
        "creator_categories": cat_str[ki],
        "creator_tone_tags": tone_str[ki],
        "creator_performance_score": cr["perf"][ki].round(1),
        "creator_rating_avg": rating_avg.round(2),
        "creator_rating_count": k_done,
        "creator_late_deliveries": late,
        "creator_declines": declines,
        "creator_reliability_score": reliability,
        "creator_delivery_days_avg": cr["deliv"][ki].round(1),
        "creator_response_hours": cr["resp"][ki].round(1),
        "creator_accepts_gifted": gifted_ok.astype(int),
        "creator_accepts_paid": cr["paid"][ki].astype(int),
        "creator_follower_growth_30d_pct": cr["growth"][ki].round(2),
        "creator_comment_like_ratio": cr["clr"][ki].round(4),
        "price_to_ask_ratio": price_ratio.round(3),
        "audience_share_target": np.where(cr["no_aud"][ki], np.nan, share).round(4),
        "audience_age_match": age_match.round(3),
        "comp_category": comp_category.round(4),
        "comp_style": comp_style.round(4),
        "comp_audience": comp_audience.round(4),
        "comp_performance": comp_performance.round(4),
        "comp_reliability": comp_reliability.round(4),
        "comp_history": comp_history.round(4),
        "out_accepted": accepted.astype(int),
        "out_on_time": np.where(accepted, ontime.astype(int), np.nan),
        "out_views_ratio": np.where(accepted, views_ratio, np.nan).round(3),
        "out_brand_rating": np.where(accepted & ~rating_missing, rating, np.nan),
        "fit_score": fit_score.round(4),
    })
    # résultats inexploitables (campagne annulée)
    for col in ("out_accepted", "out_on_time", "out_views_ratio", "out_brand_rating", "fit_score"):
        df.loc[cancelled, col] = np.nan
    return inject_mess(rng, df)


def inject_mess(rng, df: pd.DataFrame) -> pd.DataFrame:
    """Défauts de qualité réalistes dans les colonnes brutes (les composantes ``comp_*`` restent celles du journal)."""
    n = len(df)
    # engagement manquant (plus souvent chez les petits comptes) et pourcentage saisi au lieu d'une fraction
    p_miss = np.where(df["creator_tier"].eq("NANO"), 0.14, 0.06)
    df.loc[rng.random(n) < p_miss, "creator_engagement_rate"] = np.nan
    bad = rng.random(n) < 0.0015
    df.loc[bad, "creator_engagement_rate"] = (df.loc[bad, "creator_engagement_rate"] * 100).round(2)
    df.loc[rng.random(n) < 0.03, "price_to_ask_ratio"] = np.nan
    df.loc[rng.random(n) < 0.02, "creator_avg_views"] = np.nan
    df.loc[rng.random(n) < 0.12, "audience_age_match"] = np.nan
    df.loc[rng.random(n) < 0.05, "creator_follower_growth_30d_pct"] = np.nan
    df.loc[rng.random(n) < 0.0005, "creator_rating_avg"] = 7.5  # note impossible (> 5)
    df.loc[rng.random(n) < 0.0005, "creator_delivery_days_avg"] = -1.0  # durée négative
    # libellés de pays incohérents
    for col in ("creator_country", "campaign_target_country"):
        alias = rng.random(n) < 0.02
        pick = rng.integers(0, 3, n)
        values = df[col].astype(object).to_numpy().copy()
        mapping = {"TN": ["tn", "Tunisie", " TN"], "FR": ["fr", "France", " FR"], "MA": ["ma", "Maroc", " MA"],
                   "DZ": ["dz", "Algérie", " DZ"], "EG": ["eg", "Egypte", " EG"], "SA": ["sa", "KSA", " SA"]}
        for i in np.flatnonzero(alias):
            options = mapping.get(values[i])
            if options:
                values[i] = options[pick[i]]
        df[col] = values
    # doublons exacts (réexports)
    dup = df.sample(frac=0.003, random_state=int(rng.integers(0, 2 ** 31 - 1)))
    out = pd.concat([df, dup], ignore_index=True)
    return out.sample(frac=1.0, random_state=int(rng.integers(0, 2 ** 31 - 1))).reset_index(drop=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--rows", type=int, default=400_000)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--out", default="data/brand_fit_dataset.csv")
    args = parser.parse_args()
    df = generate(args.rows, args.seed)
    path = Path(args.out)
    path.parent.mkdir(parents=True, exist_ok=True)
    df.to_csv(path, index=False)
    print(f"{len(df):,} lignes, {df.shape[1]} colonnes -> {path} ({path.stat().st_size / 1e6:.1f} Mo)")


if __name__ == "__main__":
    main()
