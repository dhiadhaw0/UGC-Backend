package com.yougc.config;

import com.yougc.enums.PaymentProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Passerelle de paiement utilisée pour les <b>nouveaux</b> paiements et comptes de versement
 * ({@code PAYMENTS_PROVIDER}, {@code STRIPE} par défaut). Une valeur inconnue fait échouer le démarrage. Les paiements
 * et comptes existants gardent la passerelle qui les a créés (colonne {@code provider}).
 */
@ConfigurationProperties(prefix = "yougc.payments")
public record PaymentsProperties(@DefaultValue("STRIPE") PaymentProvider provider) {
}
