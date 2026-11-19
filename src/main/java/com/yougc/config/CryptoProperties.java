package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Clé de chiffrement des champs sensibles (adresses de livraison) : AES-256, Base64 de 32 octets, fournie par la
 * variable d'environnement {@code ENCRYPTION_KEY} — jamais dans le dépôt. Obligatoire : l'application ne démarre pas sans elle.
 */
@ConfigurationProperties(prefix = "yougc.crypto")
public record CryptoProperties(String key) {
}
