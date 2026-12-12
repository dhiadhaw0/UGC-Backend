package com.yougc.service;

/** Envoi d'e-mails transactionnels. Implémentation SMTP (MailHog en local) ; remplaçable dans les tests. */
public interface EmailSender {

    void send(String to, String subject, String body);

    /**
     * Envoi avec une version HTML en plus du texte brut. Par défaut, seul le texte part : une implémentation qui sait
     * envoyer de l'HTML (SMTP) la surcharge.
     */
    default void send(String to, String subject, String text, String html) {
        send(to, subject, text);
    }
}
