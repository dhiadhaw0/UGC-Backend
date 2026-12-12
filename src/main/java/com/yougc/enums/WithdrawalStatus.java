package com.yougc.enums;

/** Cycle d'une demande de retrait : ouverte, payée (virement fait par l'admin), refusée (solde rendu) ou annulée par le créateur. */
public enum WithdrawalStatus {
    REQUESTED, PAID, REJECTED, CANCELLED
}
