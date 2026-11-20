package com.yougc.support;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Faux démon clamd : parle le vrai protocole INSTREAM (commande {@code zINSTREAM}, blocs précédés de leur longueur sur
 * 4 octets, fin par une longueur nulle) et reconnaît la chaîne de test EICAR. Permet de tester ClamAvScanner et toute la
 * chaîne d'analyse sans moteur externe.
 */
public class FakeClamd implements AutoCloseable {

    /** Chaîne de test standard EICAR : inoffensive, détectée par tous les antivirus. */
    public static final String EICAR = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    public enum Mode { NORMAL, ERROR_ANSWER }

    private volatile ServerSocket server;
    private volatile Mode mode = Mode.NORMAL;
    private final AtomicInteger scans = new AtomicInteger();
    private final int fixedPort;

    public FakeClamd() throws IOException {
        this(0);
    }

    private FakeClamd(int port) throws IOException {
        this.server = new ServerSocket(port);
        this.fixedPort = server.getLocalPort();
        accept(server);
    }

    public int port() {
        return fixedPort;
    }

    public int scans() {
        return scans.get();
    }

    public void mode(Mode mode) {
        this.mode = mode;
    }

    /** Simule un clamd arrêté : les connexions sont refusées. */
    public void stop() throws IOException {
        server.close();
    }

    /** Redémarre sur le même port. */
    public void start() throws IOException {
        server = new ServerSocket(fixedPort);
        accept(server);
    }

    private void accept(ServerSocket socket) {
        Thread t = new Thread(() -> {
            while (!socket.isClosed()) {
                try {
                    Socket client = socket.accept();
                    Thread handler = new Thread(() -> handle(client), "fake-clamd-client");
                    handler.setDaemon(true);
                    handler.start();
                } catch (IOException e) {
                    return;
                }
            }
        }, "fake-clamd");
        t.setDaemon(true);
        t.start();
    }

    private void handle(Socket client) {
        try (client) {
            DataInputStream in = new DataInputStream(client.getInputStream());
            byte[] command = new byte[10];
            in.readFully(command);
            if (!"zINSTREAM\0".equals(new String(command, StandardCharsets.US_ASCII))) {
                answer(client.getOutputStream(), "UNKNOWN COMMAND");
                return;
            }
            ByteArrayOutputStream content = new ByteArrayOutputStream();
            while (true) {
                int length = in.readInt();
                if (length == 0) {
                    break;
                }
                byte[] chunk = new byte[length];
                in.readFully(chunk);
                content.write(chunk);
            }
            scans.incrementAndGet();
            if (mode == Mode.ERROR_ANSWER) {
                answer(client.getOutputStream(), "INSTREAM size limit exceeded. ERROR");
            } else if (content.toString(StandardCharsets.ISO_8859_1).contains("EICAR-STANDARD-ANTIVIRUS-TEST-FILE")) {
                answer(client.getOutputStream(), "stream: Eicar-Test-Signature FOUND");
            } else {
                answer(client.getOutputStream(), "stream: OK");
            }
        } catch (IOException ignored) {
            // le client a fermé la connexion
        }
    }

    private static void answer(OutputStream out, String text) throws IOException {
        out.write((text + "\0").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
