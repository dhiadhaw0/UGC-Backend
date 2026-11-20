package com.yougc.service;

import com.yougc.config.AntivirusProperties;
import com.yougc.support.FakeClamd;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Vrai moteur ClamAV (image officielle, signatures téléchargées au démarrage) : le client INSTREAM détecte la chaîne de
 * test EICAR et laisse passer un fichier sain, y compris au-delà de la taille d'un bloc. C'est le seul test qui exige un
 * accès réseau pour les signatures ; le reste de la chaîne est couvert par {@code AntivirusIT} avec un faux démon.
 */
class ClamAvEngineIT {

    private static GenericContainer<?> clamav;
    private static ClamAvScanner scanner;

    @BeforeAll
    static void startEngine() {
        clamav = new GenericContainer<>(DockerImageName.parse("clamav/clamav:1.4"))
                .withExposedPorts(3310)
                .withEnv("CLAMD_CONF_StreamMaxLength", "100M")
                .waitingFor(Wait.forLogMessage(".*socket found, clamd started.*\\n", 1).withStartupTimeout(Duration.ofMinutes(8)));
        clamav.start();
        scanner = new ClamAvScanner(new AntivirusProperties(true, clamav.getHost(), clamav.getMappedPort(3310),
                5_000, 120_000, 65_536, 5, 20));
    }

    @AfterAll
    static void stopEngine() {
        if (clamav != null) {
            clamav.stop();
        }
    }

    @Test
    void theRealEngineDetectsEicar() throws Exception {
        VirusScanner.ScanResult result = scanner.scan(new ByteArrayInputStream(FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1)));

        assertThat(result.clean()).isFalse();
        assertThat(result.signature()).containsIgnoringCase("eicar");
    }

    @Test
    void theRealEngineAcceptsACleanMultiChunkFile() throws Exception {
        assertThat(scanner.scan(new ByteArrayInputStream(new byte[3_000_000])).clean()).isTrue();
    }
}
