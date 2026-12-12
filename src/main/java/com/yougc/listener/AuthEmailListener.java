package com.yougc.listener;

import com.yougc.service.EmailSender;

import com.yougc.event.EmailVerificationRequestedEvent;
import com.yougc.event.PasswordResetRequestedEvent;
import com.yougc.util.AuthEmailTemplates;
import com.yougc.util.EmailLayout;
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
        AuthEmailTemplates.Rendered mail = AuthEmailTemplates.emailVerification(event.locale(), event.firstName(), link);
        deliver(event.email(), mail, event.locale(), EmailLayout.Cta.VERIFY_EMAIL, link);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPasswordReset(PasswordResetRequestedEvent event) {
        String link = appBaseUrl + "/reset-password?token=" + event.rawToken();
        AuthEmailTemplates.Rendered mail = AuthEmailTemplates.passwordReset(event.locale(), event.firstName(), link);
        deliver(event.email(), mail, event.locale(), EmailLayout.Cta.RESET_PASSWORD, link);
    }

    /** Texte brut inchangé, plus une version HTML dont le lien devient un bouton. */
    private void deliver(String to, AuthEmailTemplates.Rendered mail, String locale, EmailLayout.Cta cta, String link) {
        String subject = mail.subject();
        try {
            String html = EmailLayout.html(locale, subject, mail.body().replace(link, ""), cta, link);
            sender.send(to, subject, mail.body(), html);
        } catch (RuntimeException e) {
            log.error("Could not send e-mail '{}' (user can request another one): {}", subject, e.getMessage());
        }
    }
}
