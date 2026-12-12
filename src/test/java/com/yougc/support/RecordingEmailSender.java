package com.yougc.support;

import com.yougc.service.EmailSender;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Remplace le SMTP dans les tests : conserve les e-mails « envoyés » pour en extraire les jetons. */
public class RecordingEmailSender implements EmailSender {

    /** {@code html} : version HTML, ou null pour un message en texte seul. */
    public record Mail(String to, String subject, String body, String html) {
    }

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    private final List<Mail> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String to, String subject, String body) {
        sent.add(new Mail(to, subject, body, null));
    }

    @Override
    public void send(String to, String subject, String text, String html) {
        sent.add(new Mail(to, subject, text, html));
    }

    public List<Mail> sentTo(String email) {
        return sent.stream().filter(m -> m.to().equalsIgnoreCase(email)).toList();
    }

    /** Jeton du dernier e-mail envoyé à cette adresse (lien {@code ...?token=XYZ}). */
    public Optional<String> lastToken(String email) {
        List<Mail> mails = sentTo(email);
        if (mails.isEmpty()) {
            return Optional.empty();
        }
        Matcher m = TOKEN.matcher(mails.get(mails.size() - 1).body());
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    public void clear() {
        sent.clear();
    }
}
