package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Antivirus ClamAV (démon clamd, protocole INSTREAM). Désactivé en développement : les fichiers sont alors enregistrés
 * CLEAN. Le profil {@code prod} impose {@code enabled=true}.
 *
 * @param maxAttempts  nombre d'échecs d'analyse avant de classer le fichier ERROR (relance manuelle par un administrateur)
 * @param batchSize    fichiers analysés par exécution du job
 */
@ConfigurationProperties(prefix = "yougc.antivirus")
public record AntivirusProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("localhost") String host,
        @DefaultValue("3310") int port,
        @DefaultValue("5000") int connectTimeoutMs,
        @DefaultValue("300000") int readTimeoutMs,
        @DefaultValue("65536") int chunkBytes,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("20") int batchSize) {
}
