package com.yougc.enums;

/** Type de document émis à la libération d'une part : facture de commission (fiscale), relevé de paiement (non fiscal) ou certificat de retenue à la source. */
public enum InvoiceKind {
    COMMISSION_INVOICE,
    PAYOUT_STATEMENT,
    WITHHOLDING_CERTIFICATE
}
