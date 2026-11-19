package com.yougc.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Petit client STOMP pour les tests : se connecte avec un JWT, s'abonne, envoie, et collecte ce qu'il reçoit. */
public class StompTestClient implements AutoCloseable {

    private final WebSocketStompClient client;
    private StompSession session;
    private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
    private volatile boolean disconnected;

    public StompTestClient(ObjectMapper mapper) {
        client = new WebSocketStompClient(new StandardWebSocketClient());
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        client.setMessageConverter(converter);
    }

    /** @param token JWT d'accès, ou null pour ne pas envoyer d'en-tête Authorization */
    public StompTestClient connect(int port, String token) throws Exception {
        StompHeaders headers = new StompHeaders();
        if (token != null) {
            headers.add("Authorization", "Bearer " + token);
        }
        session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), headers,
                new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders h, Object payload) {
                        errors.add(String.valueOf(h.getFirst("message")));
                    }

                    @Override
                    public void handleTransportError(StompSession s, Throwable ex) {
                        disconnected = true;
                        errors.add("transport: " + ex.getMessage());
                    }
                }).get(10, TimeUnit.SECONDS);
        return this;
    }

    /** S'abonne ; les messages reçus (désérialisés en {@code type}) arrivent dans la file retournée. */
    public <T> BlockingQueue<T> subscribe(String destination, Class<T> type) {
        BlockingQueue<T> queue = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return type;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.add((T) payload);
            }
        });
        return queue;
    }

    public void send(String destination, Object payload) {
        session.send(destination, payload);
    }

    /** Prochaine erreur (ERROR STOMP ou fermeture de transport), ou null après {@code seconds} secondes. */
    public String nextError(int seconds) throws InterruptedException {
        return errors.poll(seconds, TimeUnit.SECONDS);
    }

    public boolean isConnected() {
        return session != null && session.isConnected() && !disconnected;
    }

    @Override
    public void close() {
        try {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        } catch (RuntimeException ignored) {
            // le serveur a déjà fermé la connexion (rejet d'une frame) : rien à déconnecter
        }
        client.stop();
    }

    /** Pour les assertions : la commande STOMP ERROR. */
    public static final StompCommand ERROR = StompCommand.ERROR;
}
