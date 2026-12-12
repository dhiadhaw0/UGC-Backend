package com.yougc.enums;

/** Étapes de la checklist d'accueil (calculées par le serveur, jamais saisies). */
public enum OnboardingStep {
    /** Créateur : bio et lieu renseignés. Marque : secteur et présentation renseignés. */
    PROFILE,
    /** Créateur : au moins un élément de portfolio. */
    PORTFOLIO,
    /** Créateur : fourchette de tarifs renseignée. */
    RATES,
    /** Créateur : compte de paiement prêt, ou portefeuille choisi. */
    PAYOUT,
    /** Créateur : profil validé par l'équipe (informatif, hors de son contrôle). */
    VERIFIED,
    /** Marque : une production, une mission ou une campagne créée. */
    FIRST_PROJECT,
    /** Marque : un premier paiement encaissé. */
    FIRST_PAYMENT
}
