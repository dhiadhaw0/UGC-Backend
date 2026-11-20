package com.yougc.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Push « à blanc » tant que FCM n'est pas configuré : le jeton n'est jamais journalisé en entier. */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "yougc.fcm.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingPushSender.class);

    @Override
    public void send(String deviceToken, String title, String body, Map<String, Object> data) {
        String tail = deviceToken.length() > 6 ? deviceToken.substring(deviceToken.length() - 6) : deviceToken;
        log.info("Push (not delivered, FCM not configured) to device …{}: {}", tail, title);
    }
}
