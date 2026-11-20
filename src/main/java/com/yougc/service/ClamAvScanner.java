package com.yougc.service;

import com.yougc.config.AntivirusProperties;
import org.springframework.stereotype.Service;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Client du démon clamd (protocole INSTREAM, sur TCP) : le fichier est envoyé par blocs précédés de leur longueur, le
 * démon répond {@code stream: OK}, {@code stream: <signature> FOUND} ou {@code ... ERROR}. Aucun fichier n'est écrit sur
 * le disque du backend.
 */
@Service
public class ClamAvScanner implements VirusScanner {

    private final AntivirusProperties props;

    public ClamAvScanner(AntivirusProperties props) {
        this.props = props;
    }

    @Override
    public ScanResult scan(InputStream content) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(props.host(), props.port()), props.connectTimeoutMs());
            socket.setSoTimeout(props.readTimeoutMs());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            byte[] buffer = new byte[props.chunkBytes()];
            int read;
            while ((read = content.read(buffer)) > 0) {
                out.writeInt(read);          // longueur du bloc, 4 octets big-endian
                out.write(buffer, 0, read);
            }
            out.writeInt(0);                 // fin du flux
            out.flush();
            return parse(new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII));
        } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
            throw new ScannerUnavailableException("clamd unreachable: " + e.getMessage(), e);
        }
    }

    /** Lit la réponse de clamd (terminée par un octet nul). Package-private pour les tests. */
    static ScanResult parse(String raw) {
        String answer = raw.replace("\0", "").trim();
        if (answer.endsWith("OK")) {
            return ScanResult.ok();
        }
        if (answer.endsWith("FOUND")) {
            String signature = answer.replaceFirst("^stream:\s*", "").replaceFirst("\s*FOUND$", "");
            return ScanResult.infected(signature.isBlank() ? "UNKNOWN" : signature);
        }
        // « ... ERROR » (limite de taille dépassée, mémoire, …) ou réponse vide : le fichier n'a PAS été déclaré sain
        throw new ScanFailedException("clamd answered: " + (answer.isEmpty() ? "<empty>" : answer));
    }
}
