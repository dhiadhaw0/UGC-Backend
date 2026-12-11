package com.yougc.enums;

/**
 * Passerelle de paiement qui a encaissé un paiement ou qui porte le compte de versement d'un créateur. Ajouter une
 * valeur = un adaptateur {@code PaymentGateway} + une migration qui élargit les contraintes CHECK de
 * {@code payments.provider} et {@code creator_payout_accounts.provider}.
 */
public enum PaymentProvider {
    STRIPE
}
