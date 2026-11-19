package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Stockage S3 compatible (MinIO en local, S3 / R2 en production). Identifiants par variables d'environnement. */
@ConfigurationProperties(prefix = "yougc.storage")
public record StorageProperties(
        String endpoint,
        @DefaultValue("eu-west-3") String region,
        String bucket,
        String accessKey,
        String secretKey,
        @DefaultValue("true") boolean pathStyle,
        @DefaultValue("10") int presignTtlMinutes,
        @DefaultValue("15728640") long maxImageBytes,      // 15 Mo
        @DefaultValue("524288000") long maxVideoBytes) {   // 500 Mo
}
