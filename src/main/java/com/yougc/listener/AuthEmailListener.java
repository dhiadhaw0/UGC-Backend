package com.yougc.listener;

import com.yougc.service.EmailSender;

import com.yougc.event.EmailVerificationRequestedEvent;
import com.yougc.event.PasswordResetRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Envoie les e-mails d'authentification APRÈS la validation de la transaction (jamais d'e-mail pour une
 * inscription annulée). Un échec SMTP est journalisé mais ne fait pas échouer la requête
 * (l'utilisateur peut redemander un e-mail).
 */
@Component
public class AuthEmailListener {

    private static final Logger log = LoggerFactory.getLogger(AuthEmailListener.class);

    private final EmailSender sender;
    private final String appBaseUrl;

    public AuthEmailListener(EmailSender sender, @Value("${yougc.app.base-url:http://localhost:3000}") String appBaseUrl) {
        this.sender = sender;
        this.appBaseUrl = appBaseUrl;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onEmailVerification(EmailVerificationRequestedEvent event) {
        String link = appBaseUrl + "/verify-email?token=" + event.rawToken();
        String name = event.firstName() == null ? "" : " " + event.firstName();
        String body = """
                Bonjour%s,

                Bienvenue sur YouGC ! Confirmez votre adresse e-mail en cliquant sur ce lien (valable 48 h) :
                %s

                Hello%s, welcome to YouGC! Confirm your e-mail address with the link above (valid for 48 h).
                """.formatted(name, link, name);
        deliver(event.email(), "YouGC — Confirmez votre e-mail / Confirm your e-mail", body);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPasswordReset(PasswordResetRequestedEvent event) {
        String link = appBaseUrl + "/reset-password?token=" + event.rawToken();
        String name = event.firstName() == null ? "" : " " + event.firstName();
        String body = """
                Bonjour%s,

                Vous avez demandé la réinitialisation de votre mot de passe. Lien valable 1 h :
                %s

                Si vous n'êtes pas à l'origine de cette demande, ignorez ce message.

                Hello%s, use the link above to reset your password (valid for 1 h). Ignore this message if it wasn't you.
                """.formatted(name, link, name);
        deliver(event.email(), "YouGC — Réinitialisation du mot de passe / Password reset", body);
    }

    private void deliver(String to, String subject, String body) {
        try {
            sender.send(to, subject, body);
        } catch (RuntimeException e) {
            log.error("Could not send e-mail '{}' (user can request another one): {}", subject, e.getMessage());
        }
    }
}
