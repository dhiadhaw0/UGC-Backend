package com.yougc.security;

import com.yougc.service.ChatService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.security.Principal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sécurité du WebSocket STOMP. Le handshake HTTP est public ; ensuite :
 * <ul>
 *   <li>CONNECT : l'en-tête {@code Authorization: Bearer <JWT d'accès>} est obligatoire et validé ;</li>
 *   <li>SUBSCRIBE : seulement {@code /topic/conversations/{id}} dont l'utilisateur est participant,
 *       et ses files personnelles {@code /user/queue/*} ;</li>
 *   <li>SEND : seulement {@code /app/chat.send}.</li>
 * </ul>
 */
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final Pattern CONVERSATION_TOPIC =
            Pattern.compile("^/topic/conversations/([0-9a-fA-F-]{36})$");

    private final JwtDecoder decoder;
    private final JwtAuthenticationConverter converter;
    private final ObjectProvider<ChatService> chat; // ObjectProvider : évite un cycle au démarrage du broker

    public StompAuthChannelInterceptor(JwtDecoder decoder, JwtAuthenticationConverter converter,
                                       ObjectProvider<ChatService> chat) {
        this.decoder = decoder;
        this.converter = converter;
        this.chat = chat;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            accessor.setUser(authenticate(accessor.getFirstNativeHeader("Authorization")));
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            authorizeSubscription(requireUser(accessor), accessor.getDestination());
        } else if (StompCommand.SEND.equals(command)) {
            requireUser(accessor);
            if (!"/app/chat.send".equals(accessor.getDestination())) {
                throw new MessagingException("Destination not allowed");
            }
        }
        return message;
    }

    private Principal authenticate(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new MessagingException("Authentication required");
        }
        try {
            Jwt jwt = decoder.decode(authorization.substring(7).trim());
            AbstractAuthenticationToken token = converter.convert(jwt);
            if (token == null) {
                throw new MessagingException("Authentication required");
            }
            return token;
        } catch (JwtException e) {
            throw new MessagingException("Invalid token");
        }
    }

    private Principal requireUser(StompHeaderAccessor accessor) {
        Principal user = accessor.getUser();
        if (user == null) {
            throw new MessagingException("Authentication required");
        }
        return user;
    }

    private void authorizeSubscription(Principal user, String destination) {
        if (destination == null) {
            throw new MessagingException("Destination required");
        }
        if (destination.startsWith("/user/queue/")) {
            return;
        }
        Matcher m = CONVERSATION_TOPIC.matcher(destination);
        if (!m.matches()) {
            throw new MessagingException("Destination not allowed");
        }
        UUID conversationId;
        try {
            conversationId = UUID.fromString(m.group(1));
        } catch (IllegalArgumentException e) {
            throw new MessagingException("Destination not allowed");
        }
        if (!chat.getObject().isParticipant(UUID.fromString(user.getName()), conversationId)) {
            throw new MessagingException("Not a participant of this conversation");
        }
    }
}
