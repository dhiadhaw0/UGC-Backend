package com.yougc.config;

import com.yougc.security.StompAuthChannelInterceptor;
import com.yougc.service.ChatService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.List;

/**
 * WebSocket STOMP natif sur {@code /ws} (sans SockJS : les apps Flutter utilisent un WebSocket standard).
 * Envoi : {@code /app/chat.send} ; abonnement : {@code /topic/conversations/{id}} ; erreurs : {@code /user/queue/errors}.
 * Broker en mémoire par instance ; le relais Redis pub/sub ({@code ChatRelay}) relie les instances entre elles.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtDecoder decoder;
    private final JwtAuthenticationConverter converter;
    private final ObjectProvider<ChatService> chat;
    private final List<String> allowedOrigins;

    public WebSocketConfig(JwtDecoder decoder, JwtAuthenticationConverter converter, ObjectProvider<ChatService> chat,
                           @Value("${yougc.cors.allowed-origins:}") List<String> allowedOrigins) {
        this.decoder = decoder;
        this.converter = converter;
        this.chat = chat;
        this.allowedOrigins = allowedOrigins.stream().filter(o -> !o.isBlank()).toList();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins.toArray(new String[0]));
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new StompAuthChannelInterceptor(decoder, converter, chat));
    }
}
