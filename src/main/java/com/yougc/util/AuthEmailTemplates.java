package com.yougc.util;

/**
 * Textes des e-mails d'authentification (vérification d'adresse, mot de passe oublié) dans la langue du compte.
 * Français : texte historique, suivi d'un résumé anglais (comptes créés avant le choix de la langue). Anglais et arabe :
 * une seule langue. Toute autre valeur : français.
 */
public final class AuthEmailTemplates {

    public record Rendered(String subject, String body) {
    }

    private AuthEmailTemplates() {
    }

    public static Rendered emailVerification(String locale, String firstName, String link) {
        String name = firstName == null ? "" : " " + firstName;
        return switch (SupportedLocales.of(locale)) {
            case SupportedLocales.EN -> new Rendered("YouGC — Confirm your e-mail", """
                    Hello%s,

                    Welcome to YouGC! Confirm your e-mail address with this link (valid for 48 h):
                    %s
                    """.formatted(name, link));
            case SupportedLocales.AR -> new Rendered("YouGC — تأكيد بريدك الإلكتروني", """
                    مرحبًا%s،

                    أهلًا بك في YouGC! أكّد عنوان بريدك الإلكتروني عبر الرابط التالي (صالح لمدة 48 ساعة):
                    %s
                    """.formatted(name, link));
            default -> new Rendered("YouGC — Confirmez votre e-mail / Confirm your e-mail", """
                    Bonjour%s,

                    Bienvenue sur YouGC ! Confirmez votre adresse e-mail en cliquant sur ce lien (valable 48 h) :
                    %s

                    Hello%s, welcome to YouGC! Confirm your e-mail address with the link above (valid for 48 h).
                    """.formatted(name, link, name));
        };
    }

    public static Rendered passwordReset(String locale, String firstName, String link) {
        String name = firstName == null ? "" : " " + firstName;
        return switch (SupportedLocales.of(locale)) {
            case SupportedLocales.EN -> new Rendered("YouGC — Password reset", """
                    Hello%s,

                    You asked to reset your password. Use this link (valid for 1 h):
                    %s

                    If you didn't make this request, ignore this message.
                    """.formatted(name, link));
            case SupportedLocales.AR -> new Rendered("YouGC — إعادة تعيين كلمة المرور", """
                    مرحبًا%s،

                    لقد طلبتَ إعادة تعيين كلمة المرور. الرابط صالح لمدة ساعة واحدة:
                    %s

                    إذا لم تكن أنت صاحب الطلب، فتجاهل هذه الرسالة.
                    """.formatted(name, link));
            default -> new Rendered("YouGC — Réinitialisation du mot de passe / Password reset", """
                    Bonjour%s,

                    Vous avez demandé la réinitialisation de votre mot de passe. Lien valable 1 h :
                    %s

                    Si vous n'êtes pas à l'origine de cette demande, ignorez ce message.

                    Hello%s, use the link above to reset your password (valid for 1 h). Ignore this message if it wasn't you.
                    """.formatted(name, link, name));
        };
    }
}
