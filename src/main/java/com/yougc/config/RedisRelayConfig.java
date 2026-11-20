package com.yougc.config;

import com.yougc.service.ChatRelay;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** Abonnement de chaque instance au canal Redis du chat (désactivable : {@code yougc.chat.redis-relay=false}). */
@Configuration
@ConditionalOnProperty(name = "yougc.chat.redis-relay", havingValue = "true", matchIfMissing = true)
public class RedisRelayConfig {

    @Bean
    public RedisMessageListenerContainer chatRelayContainer(RedisConnectionFactory connectionFactory, ChatRelay relay) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(relay, new ChannelTopic(ChatRelay.CHANNEL));
        return container;
    }
}
