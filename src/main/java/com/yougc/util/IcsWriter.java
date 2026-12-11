package com.yougc.util;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Écrit un événement iCalendar (RFC 5545) : se pose dans l'agenda du téléphone ou de l'ordinateur. */
public final class IcsWriter {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private IcsWriter() {
    }

    public static String event(String uid, String title, String description, String url, Instant start, Instant end,
                               boolean cancelled, Instant stamp) {
        StringBuilder b = new StringBuilder();
        line(b, "BEGIN:VCALENDAR");
        line(b, "VERSION:2.0");
        line(b, "PRODID:-//YouGC//Rendez-vous//FR");
        line(b, "CALSCALE:GREGORIAN");
        line(b, "METHOD:PUBLISH");
        line(b, "BEGIN:VEVENT");
        line(b, "UID:" + uid);
        line(b, "DTSTAMP:" + UTC.format(stamp));
        line(b, "DTSTART:" + UTC.format(start));
        line(b, "DTEND:" + UTC.format(end));
        line(b, "SUMMARY:" + escape(title));
        String details = (description == null || description.isBlank() ? "" : description + "\n") + url;
        line(b, "DESCRIPTION:" + escape(details));
        line(b, "URL:" + url);
        line(b, "STATUS:" + (cancelled ? "CANCELLED" : "CONFIRMED"));
        line(b, "END:VEVENT");
        line(b, "END:VCALENDAR");
        return b.toString();
    }

    /** Échappement RFC 5545 : barre oblique, point-virgule, virgule et retours à la ligne. */
    static String escape(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n");
    }

    /** Une ligne, repliée à 75 octets au plus (la suite commence par une espace), terminée par CRLF. */
    private static void line(StringBuilder out, String content) {
        byte[] bytes = content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length <= 75) {
            out.append(content).append("\r\n");
            return;
        }
        StringBuilder current = new StringBuilder();
        int size = 0;
        boolean first = true;
        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int n = ch.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            int limit = first ? 75 : 74; // la espace de continuation compte dans les 75 octets
            if (size + n > limit) {
                out.append(first ? "" : " ").append(current).append("\r\n");
                current.setLength(0);
                size = 0;
                first = false;
                continue;
            }
            current.append(ch);
            size += n;
            i += Character.charCount(cp);
        }
        out.append(first ? "" : " ").append(current).append("\r\n");
    }
}
