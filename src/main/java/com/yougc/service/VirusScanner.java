package com.yougc.service;

import java.io.IOException;
import java.io.InputStream;

/** Port d'analyse antivirus : l'implémentation de production parle à ClamAV, les tests peuvent en fournir une autre. */
public interface VirusScanner {

    /**
     * Analyse un flux.
     *
     * @throws ScannerUnavailableException le moteur est injoignable : on réessaiera plus tard, sans compter d'échec
     * @throws ScanFailedException         le moteur a répondu qu'il ne peut pas analyser ce fichier (taille, erreur interne)
     */
    ScanResult scan(InputStream content) throws IOException;

    /** @param clean true si aucun virus ; sinon {@code signature} nomme la détection */
    record ScanResult(boolean clean, String signature) {
        public static ScanResult ok() {
            return new ScanResult(true, null);
        }

        public static ScanResult infected(String signature) {
            return new ScanResult(false, signature);
        }
    }

    class ScanFailedException extends RuntimeException {
        public ScanFailedException(String message) {
            super(message);
        }
    }

    class ScannerUnavailableException extends RuntimeException {
        public ScannerUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }

        public ScannerUnavailableException(String message) {
            super(message);
        }
    }
}
