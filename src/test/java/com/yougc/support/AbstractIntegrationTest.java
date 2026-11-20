package com.yougc.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

import java.net.URI;

/**
 * Base des tests d'intégration : PostgreSQL 16, Redis 7 et MinIO réels (Testcontainers), partagés par toute la
 * suite. Les migrations Flyway sont rejouées sur un vrai PostgreSQL. L'horloge est pilotable ({@link TestClock})
 * et les e-mails sont enregistrés ({@link RecordingEmailSender}).
 * Convention : les classes d'intégration se terminent par {@code IT} (exécutées par failsafe).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestSupportConfig.class)
public abstract class AbstractIntegrationTest {

    static final String TEST_BUCKET = "yougc-test";

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("yougc")
            .withUsername("yougc")
            .withPassword("yougc");

    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static final MinIOContainer MINIO = new MinIOContainer(
            DockerImageName.parse("chainguard/minio:latest").asCompatibleSubstituteFor("minio/minio"));

    /** Faux Stripe : toutes les requêtes sortantes de StripeGateway arrivent ici. */
    protected static final WireMockServer WIREMOCK =
            new WireMockServer(WireMockConfiguration.options().dynamicPort().extensions(new StripeResponseTransformer(), new AiScoreTransformer(),
                    new AiViewsTransformer(), new AiOptimizeTransformer()));

    static {
        WIREMOCK.start();
        POSTGRES.start();
        REDIS.start();
        MINIO.start();
        try (S3Client s3 = S3Client.builder()
                .endpointOverride(URI.create(MINIO.getS3URL()))
                .region(Region.EU_WEST_3)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(MINIO.getUserName(), MINIO.getPassword())))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build()) {
            s3.createBucket(b -> b.bucket(TEST_BUCKET));
        }
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("yougc.stripe.api-base", WIREMOCK::baseUrl);
        registry.add("yougc.ai.base-url", WIREMOCK::baseUrl); // le service IA est simulé par WireMock
        registry.add("yougc.storage.endpoint", MINIO::getS3URL);
        registry.add("yougc.storage.access-key", MINIO::getUserName);
        registry.add("yougc.storage.secret-key", MINIO::getPassword);
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected TestClock clock;

    @Autowired
    protected RecordingEmailSender mailbox;

    @BeforeEach
    void resetStripe() {
        WIREMOCK.resetAll();
        StripeStubs.install(WIREMOCK);
    }

    @Autowired
    private CircuitBreakerRegistry allCircuitBreakers;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** Un test qui provoque des pannes (Stripe, IA) ne doit pas laisser un disjoncteur ouvert au test suivant. */
    @AfterEach
    void resetCircuitBreakers() {
        allCircuitBreakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }
}
