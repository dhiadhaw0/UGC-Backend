package com.yougc.util;

import java.util.Locale;

/**
 * Habillage HTML des e-mails transactionnels : un seul gabarit (mise en page en tableaux et styles en ligne, pour tous les
 * clients de messagerie), aux couleurs de la marque, dans la langue du destinataire (sens de lecture inclus pour l'arabe).
 * Tout texte inséré est échappé : un titre de mission ou un nom saisi par un utilisateur ne peut jamais injecter de balise.
 * Le texte brut reste envoyé avec l'HTML (clients sans HTML, lecteurs d'écran, antispam).
 */
public final class EmailLayout {

    /** Texte du bouton d'action. */
    public enum Cta {
        OPEN_APP("Ouvrir YouGC", "Open YouGC", "افتح YouGC"),
        VERIFY_EMAIL("Confirmer mon e-mail", "Confirm my e-mail", "تأكيد بريدي الإلكتروني"),
        RESET_PASSWORD("Choisir un nouveau mot de passe", "Choose a new password", "اختيار كلمة مرور جديدة");

        private final String fr;
        private final String en;
        private final String ar;

        Cta(String fr, String en, String ar) {
            this.fr = fr;
            this.en = en;
            this.ar = ar;
        }

        String label(String locale) {
            return switch (locale) {
                case SupportedLocales.EN -> en;
                case SupportedLocales.AR -> ar;
                default -> fr;
            };
        }
    }

    private static final String INK = "#14120b";
    private static final String SUN = "#ffc21a";
    private static final String CREAM = "#fbf5e6";
    private static final String MUTED = "#6b6455";

    private EmailLayout() {
    }

    /**
     * @param locale  langue du destinataire (fr, en, ar ; toute autre valeur : français)
     * @param title   titre de l'e-mail (aussi son objet)
     * @param body    texte brut ; les lignes vides séparent les paragraphes
     * @param cta     bouton d'action, ou {@code null}
     * @param ctaUrl  adresse du bouton (https, ou http en local) ; sans adresse valide, pas de bouton
     */
    public static String html(String locale, String title, String body, Cta cta, String ctaUrl) {
        String lang = SupportedLocales.of(locale);
        boolean rtl = lang.equals(SupportedLocales.AR);
        String dir = rtl ? "rtl" : "ltr";
        String align = rtl ? "right" : "left";
        StringBuilder paragraphs = new StringBuilder();
        for (String block : (body == null ? "" : body.strip()).split("\\R\\s*\\R")) {
            if (!block.isBlank()) {
                paragraphs.append("<p style=\"margin:0 0 16px;font-size:16px;line-height:1.55;color:").append(INK).append("\">")
                        .append(escape(block.strip()).replaceAll("\\R", "<br>")).append("</p>");
            }
        }
        String button = "";
        if (cta != null && isSafeUrl(ctaUrl)) {
            String url = escape(ctaUrl);
            button = "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:24px 0 8px\"><tr><td "
                    + "style=\"background:" + SUN + ";border-radius:999px\"><a href=\"" + url + "\" style=\"display:inline-block;"
                    + "padding:14px 28px;font-size:16px;font-weight:700;color:" + INK + ";text-decoration:none\">"
                    + escape(cta.label(lang)) + "</a></td></tr></table>"
                    + "<p style=\"margin:8px 0 0;font-size:12px;line-height:1.5;color:" + MUTED + ";word-break:break-all\">" + url + "</p>";
        }
        return "<!DOCTYPE html><html lang=\"" + lang + "\" dir=\"" + dir + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + escape(title) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:" + CREAM + ";font-family:'Plus Jakarta Sans',Segoe UI,Roboto,Arial,sans-serif\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:" + CREAM + "\"><tr>"
                + "<td align=\"center\" style=\"padding:24px 12px\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px\">"
                + "<tr><td style=\"background:" + INK + ";border-radius:24px 24px 0 0;padding:20px 28px;text-align:" + align + "\">"
                + "<span style=\"font-size:22px;font-weight:800;color:" + SUN + "\">YouGC</span></td></tr>"
                + "<tr><td style=\"background:#ffffff;padding:28px;text-align:" + align + ";direction:" + dir + "\">"
                + "<h1 style=\"margin:0 0 16px;font-size:22px;line-height:1.3;color:" + INK + "\">" + escape(title) + "</h1>"
                + paragraphs + button + "</td></tr>"
                + "<tr><td style=\"background:#ffffff;border-radius:0 0 24px 24px;padding:0 28px 24px;text-align:" + align
                + ";direction:" + dir + "\"><p style=\"margin:0;border-top:1px solid #eadfc4;padding-top:16px;font-size:12px;"
                + "line-height:1.5;color:" + MUTED + "\">" + escape(footer(lang)) + "</p></td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    static String footer(String lang) {
        return switch (lang) {
            case SupportedLocales.EN -> "You receive this e-mail because you have a YouGC account. You can choose which "
                    + "notifications you get in Settings › Notifications.";
            case SupportedLocales.AR -> "تصلك هذه الرسالة لأن لديك حسابًا على YouGC. يمكنك اختيار الإشعارات التي تتلقاها من "
                    + "الإعدادات ‹ الإشعارات.";
            default -> "Vous recevez cet e-mail parce que vous avez un compte YouGC. Vous choisissez vos notifications dans "
                    + "Réglages › Notifications.";
        };
    }

    /** Échappement HTML (texte et attributs). */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** Seuls http(s) sont acceptés : jamais de lien {@code javascript:} dans un e-mail. */
    static boolean isSafeUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }
}
