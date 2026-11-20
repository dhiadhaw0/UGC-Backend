package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Limitation de débit (Redis, fenêtre fixe). Les limites par route d'authentification s'appliquent par adresse IP
 * (derrière un proxy : {@code server.forward-headers-strategy=native} et proxies de confiance, voir le README) ;
 * la limite générale s'applique par utilisateur connecté, à défaut par IP.
 */
@ConfigurationProperties(prefix = "yougc.rate-limit")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("10") int loginLimit,      // par minute et par IP
        @DefaultValue("5") int registerLimit,    // par 10 minutes et par IP
        @DefaultValue("5") int recoveryLimit,    // par 10 minutes et par IP (mot de passe oublié, vérification d'e-mail)
        @DefaultValue("30") int refreshLimit,    // par minute et par IP
        @DefaultValue("300") int apiLimit) {     // par minute et par utilisateur connecté (à défaut, par IP)
}
