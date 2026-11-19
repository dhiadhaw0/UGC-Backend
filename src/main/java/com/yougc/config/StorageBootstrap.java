package com.yougc.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Crée le bucket au démarrage si {@code yougc.storage.create-bucket=true} (profil local avec MinIO).
 * En production le bucket est provisionné par l'infrastructure : on ne le crée jamais automatiquement.
 * Un stockage indisponible ne bloque pas le démarrage (simple avertissement).
 */
@Component
public class StorageBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StorageBootstrap.class);

    private final S3Client s3;
    private final StorageProperties properties;
    private final boolean createBucket;

    public StorageBootstrap(S3Client s3, StorageProperties properties,
                            @Value("${yougc.storage.create-bucket:false}") boolean createBucket) {
        this.s3 = s3;
        this.properties = properties;
        this.createBucket = createBucket;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!createBucket) {
            return;
        }
        try {
            try {
                s3.headBucket(b -> b.bucket(properties.bucket()));
            } catch (S3Exception e) {
                if (e.statusCode() != 404) {
                    throw e;
                }
                s3.createBucket(b -> b.bucket(properties.bucket()));
                log.info("Created storage bucket '{}'", properties.bucket());
            }
        } catch (RuntimeException e) {
            log.warn("Storage bucket '{}' could not be verified/created: {}", properties.bucket(), e.getMessage());
        }
    }
}
