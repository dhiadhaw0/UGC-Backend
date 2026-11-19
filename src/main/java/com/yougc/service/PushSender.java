package com.yougc.service;

import java.util.Map;

/**
 * Envoi de notifications push. Implémentation par défaut : {@link LoggingPushSender} (journalise seulement).
 * L'adaptateur Firebase Cloud Messaging (FCM, API HTTP v1) se branche ici dès que les identifiants du projet
 * Firebase sont fournis : il suffit d'une classe {@code FcmPushSender implements PushSender}.
 */
public interface PushSender {

    void send(String deviceToken, String title, String body, Map<String, Object> data);
}
