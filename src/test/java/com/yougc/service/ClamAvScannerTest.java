package com.yougc.service;

import com.yougc.config.AntivirusProperties;
import com.yougc.service.VirusScanner.ScanFailedException;
import com.yougc.service.VirusScanner.ScanResult;
import com.yougc.service.VirusScanner.ScannerUnavailableException;
import com.yougc.support.FakeClamd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Protocole INSTREAM : découpage en blocs, lecture des réponses, panne du démon. */
class ClamAvScannerTest {

    private FakeClamd clamd;
    private ClamAvScanner scanner;

    @BeforeEach
    void start() throws IOException {
        clamd = new FakeClamd();
        // blocs de 1 Ko : un fichier de 10 Ko est envoyé en plusieurs blocs
        scanner = new ClamAvScanner(new AntivirusProperties(true, "localhost", clamd.port(), 1000, 5000, 1024, 5, 20));
    }

    @AfterEach
    void stop() throws IOException {
        clamd.close();
    }

    @Test
    void aCleanFileIsReportedClean() throws IOException {
        assertThat(scanner.scan(new ByteArrayInputStream(new byte[10_000]))).isEqualTo(ScanResult.ok());
        assertThat(clamd.scans()).isEqualTo(1);
    }

    @Test
    void anEmptyFileIsReportedClean() throws IOException {
        assertThat(scanner.scan(new ByteArrayInputStream(new byte[0])).clean()).isTrue();
    }

    @Test
    void theEicarTestStringIsDetectedEvenWhenSplitAcrossChunks() throws IOException {
        byte[] padding = new byte[1000]; // l'EICAR chevauche la frontière du premier bloc de 1 024 octets
        byte[] eicar = FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1);
        byte[] file = new byte[padding.length + eicar.length];
        System.arraycopy(padding, 0, file, 0, padding.length);
        System.arraycopy(eicar, 0, file, padding.length, eicar.length);

        ScanResult result = scanner.scan(new ByteArrayInputStream(file));

        assertThat(result.clean()).isFalse();
        assertThat(result.signature()).isEqualTo("Eicar-Test-Signature");
    }

    @Test
    void anEngineErrorIsNeverReadAsClean() {
        clamd.mode(FakeClamd.Mode.ERROR_ANSWER);
        assertThatThrownBy(() -> scanner.scan(new ByteArrayInputStream(new byte[10])))
                .isInstanceOf(ScanFailedException.class).hasMessageContaining("ERROR");
    }

    @Test
    void aStoppedDaemonIsReportedUnavailableRatherThanFailed() throws IOException {
        clamd.stop();
        assertThatThrownBy(() -> scanner.scan(new ByteArrayInputStream(new byte[10]))).isInstanceOf(ScannerUnavailableException.class);
    }

    @Test
    void answersAreParsedStrictly() {
        assertThat(ClamAvScanner.parse("stream: OK\0").clean()).isTrue();
        assertThat(ClamAvScanner.parse("stream: Win.Test.EICAR_HDB-1 FOUND\0").signature()).isEqualTo("Win.Test.EICAR_HDB-1");
        assertThatThrownBy(() -> ClamAvScanner.parse("")).isInstanceOf(ScanFailedException.class);
        assertThatThrownBy(() -> ClamAvScanner.parse("stream: lstat() failed. ERROR\0")).isInstanceOf(ScanFailedException.class);
        assertThatThrownBy(() -> ClamAvScanner.parse("garbage")).isInstanceOf(ScanFailedException.class);
    }
}
