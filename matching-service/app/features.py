"""Source unique de vérité des variables du matching d'équipes YouGC.

Ce module sert à l'entraînement (notebook) ET au service IA : c'est la seule
implémentation des variables. Il ne dépend que de numpy et de la bibliothèque
standard. Les vocabulaires, imputations et bornes sont lus dans feature_spec.json,
généré par le notebook à partir du jeu d'apprentissage uniquement.

Données SYNTHÉTIQUES (projet d'entraînement hors ligne, non déployé).
"""
import json
import math
import os

import numpy as np

_HERE = os.path.dirname(os.path.abspath(__file__))
NAN = float('nan')

# Clés attendues dans le dictionnaire "brief" (un poste à pourvoir).
BRIEF_KEYS = ['slot_role', 'slot_quantity', 'slot_budget_amount', 'role_rate_ref_min',
              'role_rate_ref_max', 'brief_style', 'brand_industry', 'production_category',
              'brief_location', 'brief_lead_time_days', 'brief_timeline_days', 'brand_past_bookings']

# Clés attendues dans chaque dictionnaire "candidat" (profil du créateur à la date du brief).
CANDIDATE_KEYS = ['creator_primary_role', 'creator_location', 'creator_sectors', 'creator_languages',
                  'creator_style', 'creator_quote', 'creator_rate_min', 'creator_rate_max',
                  'creator_tier', 'creator_country', 'creator_experience_years',
                  'creator_rating_avg', 'creator_rating_count', 'creator_turnaround_days',
                  'creator_account_age_days', 'creator_n_past_bookings', 'creator_portfolio_items',
                  'creator_skills_count', 'creator_invite_accept_rate_90d', 'creator_on_time_rate',
                  'creator_avg_revisions', 'creator_dispute_count', 'creator_response_time_hours',
                  'creator_follower_growth_30d_pct', 'creator_comment_like_ratio',
                  'creator_duplicate_portfolio_flag']

CATEGORICAL = ['slot_role_code', 'brand_industry_code', 'production_category_code',
               'creator_tier_code', 'creator_country_code']

# Variante A : profil + brief + paire + variables de groupe (disponibles aujourd'hui côté backend).
A_FEATURES = [
    'brief_budget_log', 'brief_lead_time_days', 'brief_timeline_days', 'brand_past_bookings',
    'slot_quantity', 'slot_role_code', 'brand_industry_code', 'production_category_code',
    'proximity', 'sector_match', 'style_match', 'language_match', 'is_primary',
    'rate_to_slot_budget_ratio', 'rate_position_in_tier',
    'creator_quote', 'creator_tier_code', 'creator_country_code',
    'creator_experience_years', 'exp_missing',
    'creator_rating_avg', 'creator_rating_count_log', 'cold_start',
    'creator_turnaround_days', 'turnaround_missing',
    'creator_account_age_days', 'creator_n_past_bookings', 'creator_portfolio_items',
    'creator_skills_count',
    'grp_n_candidates_log', 'grp_quote_ratio_median', 'grp_quote_pct_rank',
    'grp_rating_z', 'grp_rating_pct_rank',
]
# Variante B : A + historique enrichi (acceptation, fiabilité, révisions, signaux de fraude).
B_EXTRA = ['creator_invite_accept_rate_90d', 'creator_on_time_rate', 'creator_avg_revisions',
           'creator_dispute_count', 'creator_response_time_hours',
           'creator_follower_growth_30d_pct', 'creator_comment_like_ratio',
           'creator_duplicate_portfolio_flag']
FEATURES = {'A': A_FEATURES, 'B': A_FEATURES + B_EXTRA}


def _is_missing(x):
    return x is None or (isinstance(x, float) and math.isnan(x))


def _num(x):
    """Conversion robuste vers float ; vide, None ou NaN -> nan."""
    if _is_missing(x):
        return NAN
    if isinstance(x, str):
        s = x.strip()
        if not s:
            return NAN
        try:
            return float(s)
        except ValueError:
            return NAN
    try:
        return float(x)
    except (TypeError, ValueError):
        return NAN


def _txt(x):
    return '' if _is_missing(x) else str(x).strip()


def proximity(brief_location, creator_location):
    """Règle exacte du code : 2 = identiques après trim + minuscules, 1 = inclusion, 0 sinon."""
    a = _txt(brief_location).lower()
    b = _txt(creator_location).lower()
    if not a or not b:
        return 0
    if a == b:
        return 2
    return 1 if (a in b or b in a) else 0


_SPEC_CACHE = {}


def load_spec(path=None):
    path = path or os.path.join(_HERE, 'feature_spec.json')
    if path not in _SPEC_CACHE:
        with open(path, encoding='utf-8') as fh:
            _SPEC_CACHE[path] = json.load(fh)
    return _SPEC_CACHE[path]


def _code(value, vocab):
    """Code entier d'une catégorie ; valeur inconnue -> len(vocab) (« inconnu »)."""
    v = _txt(value)
    try:
        return float(vocab.index(v))
    except ValueError:
        return float(len(vocab))


def _quote(c):
    q = _num(c.get('creator_quote'))
    if math.isnan(q):
        q = _num(c.get('creator_rate_min'))
    if math.isnan(q):
        q = _num(c.get('creator_rate_max'))
    return q


def _pct_rank(values):
    n = len(values)
    order = np.argsort(values, kind='stable')
    ranks = np.empty(n, dtype=np.float64)
    ranks[order] = np.arange(1, n + 1)
    return ranks / n


def _group_context(candidates):
    """Variables dérivées au niveau du groupe : calculées à partir de la liste complète."""
    n = len(candidates)
    quotes = np.array([_quote(c) for c in candidates], dtype=np.float64)
    if np.isnan(quotes).all():
        med = 1.0
        quotes = np.ones(n)
    else:
        med = float(np.nanmedian(quotes))
        quotes = np.where(np.isnan(quotes), med, quotes)
    ratings = np.array([_num(c.get('creator_rating_avg')) for c in candidates], dtype=np.float64)
    ratings = np.where(np.isnan(ratings), 0.0, ratings)
    sd = ratings.std()
    z = (ratings - ratings.mean()) / sd if sd > 0 else np.zeros(n)
    return {
        'quotes': quotes,
        'grp_n_candidates_log': np.full(n, math.log1p(n)),
        'grp_quote_ratio_median': quotes / med if med > 0 else np.ones(n),
        'grp_quote_pct_rank': _pct_rank(quotes),
        'grp_rating_z': z,
        'grp_rating_pct_rank': _pct_rank(ratings),
    }


def _candidate_values(brief, c, i, grp, spec):
    vocab = spec['vocab']
    quote = grp['quotes'][i]
    slot_budget = _num(brief.get('slot_budget_amount'))
    lo = _num(brief.get('role_rate_ref_min'))
    hi = _num(brief.get('role_rate_ref_max'))
    cnt = _num(c.get('creator_rating_count'))
    cnt = 0.0 if math.isnan(cnt) else cnt
    return {
        # brief / poste
        'brief_budget_log': math.log1p(slot_budget) if slot_budget > 0 else NAN,
        'brief_lead_time_days': _num(brief.get('brief_lead_time_days')),
        'brief_timeline_days': _num(brief.get('brief_timeline_days')),
        'brand_past_bookings': _num(brief.get('brand_past_bookings')),
        'slot_quantity': _num(brief.get('slot_quantity')),
        'slot_role_code': _code(brief.get('slot_role'), vocab['slot_role']),
        'brand_industry_code': _code(brief.get('brand_industry'), vocab['brand_industry']),
        'production_category_code': _code(brief.get('production_category'), vocab['production_category']),
        # paire brief x créateur
        'proximity': float(proximity(brief.get('brief_location'), c.get('creator_location'))),
        'sector_match': float(_txt(brief.get('brand_industry')) in _txt(c.get('creator_sectors')).split('|')),
        'style_match': float(_txt(c.get('creator_style')) == _txt(brief.get('brief_style'))),
        'language_match': float('fr' in _txt(c.get('creator_languages')).split(',')),
        'is_primary': float(_txt(c.get('creator_primary_role')) == _txt(brief.get('slot_role'))),
        'rate_to_slot_budget_ratio': quote / slot_budget if slot_budget > 0 else NAN,
        'rate_position_in_tier': min(max((quote - lo) / (hi - lo), 0.0), 1.0) if hi > lo else NAN,
        # profil créateur
        'creator_quote': quote,
        'creator_tier_code': _code(c.get('creator_tier'), vocab['creator_tier']),
        'creator_country_code': _code(c.get('creator_country'), vocab['creator_country']),
        'creator_experience_years': _num(c.get('creator_experience_years')),
        'exp_missing': float(math.isnan(_num(c.get('creator_experience_years')))),
        'creator_rating_avg': _num(c.get('creator_rating_avg')),
        'creator_rating_count_log': math.log1p(cnt),
        'cold_start': float(cnt == 0),
        'creator_turnaround_days': _num(c.get('creator_turnaround_days')),
        'turnaround_missing': float(math.isnan(_num(c.get('creator_turnaround_days')))),
        'creator_account_age_days': _num(c.get('creator_account_age_days')),
        'creator_n_past_bookings': _num(c.get('creator_n_past_bookings')),
        'creator_portfolio_items': _num(c.get('creator_portfolio_items')),
        'creator_skills_count': _num(c.get('creator_skills_count')),
        # historique enrichi (variante B)
        'creator_invite_accept_rate_90d': _num(c.get('creator_invite_accept_rate_90d')),
        'creator_on_time_rate': _num(c.get('creator_on_time_rate')),
        'creator_avg_revisions': _num(c.get('creator_avg_revisions')),
        'creator_dispute_count': _num(c.get('creator_dispute_count')),
        'creator_response_time_hours': _num(c.get('creator_response_time_hours')),
        'creator_follower_growth_30d_pct': _num(c.get('creator_follower_growth_30d_pct')),
        'creator_comment_like_ratio': _num(c.get('creator_comment_like_ratio')),
        'creator_duplicate_portfolio_flag': _num(c.get('creator_duplicate_portfolio_flag')),
        # variables de groupe
        'grp_n_candidates_log': grp['grp_n_candidates_log'][i],
        'grp_quote_ratio_median': grp['grp_quote_ratio_median'][i],
        'grp_quote_pct_rank': grp['grp_quote_pct_rank'][i],
        'grp_rating_z': grp['grp_rating_z'][i],
        'grp_rating_pct_rank': grp['grp_rating_pct_rank'][i],
    }


def _finish(name, v, spec):
    """Imputation (médiane d'apprentissage) puis bornage. Les catégorielles ne changent pas."""
    if name in CATEGORICAL:
        return v
    if math.isnan(v):
        v = spec['impute'][name]
    lo_hi = spec['bounds'].get(name)
    if lo_hi:
        v = min(max(v, lo_hi[0]), lo_hi[1])
    return v


def build_features(brief, candidates, spec=None, variant=None, raw=False):
    """Matrice (n_candidats x n_variables), ordre = FEATURES[variant].

    brief : dict d'un poste (voir BRIEF_KEYS) ; candidates : liste de dicts (voir CANDIDATE_KEYS).
    raw=True : sans imputation ni bornage (utilisé uniquement pour ajuster les paramètres).
    """
    spec = spec or load_spec()
    variant = variant or spec['variant']
    names = FEATURES[variant]
    n = len(candidates)
    if n == 0:
        return np.zeros((0, len(names)), dtype=np.float64)
    grp = _group_context(candidates)
    rows = np.empty((n, len(names)), dtype=np.float64)
    for i, c in enumerate(candidates):
        vals = _candidate_values(brief, c, i, grp, spec)
        for j, name in enumerate(names):
            v = vals[name]
            rows[i, j] = v if raw else _finish(name, v, spec)
    return rows


def score_from_raw(raw_scores):
    """Score borné dans [0, 1] pour l'export (sigmoïde ; monotone, donc même classement)."""
    return 1.0 / (1.0 + np.exp(-np.asarray(raw_scores, dtype=np.float64)))
