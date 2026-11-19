package com.yougc.service;

/** Envoi d'e-mails transactionnels. Implémentation SMTP (MailHog en local) ; remplaçable dans les tests. */
public interface EmailSender {

    void send(String to, String subject, String body);
}
