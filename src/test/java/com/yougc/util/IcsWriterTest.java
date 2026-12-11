package com.yougc.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class IcsWriterTest {

    private static final Instant START = Instant.parse("2026-12-14T09:30:00Z");

    @Test
    void anEventHasTheRequiredPartsInUtcWithCrlfLines() {
        String ics = IcsWriter.event("abc@yougc", "Point d'étape", null, "https://meet.jit.si/yougc-1", START,
                START.plusSeconds(3600), false, Instant.parse("2026-12-12T08:00:00Z"));

        assertThat(ics).startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n").endsWith("END:VEVENT\r\nEND:VCALENDAR\r\n");
        assertThat(ics).contains("UID:abc@yougc\r\n").contains("DTSTART:20261214T093000Z\r\n").contains("DTEND:20261214T103000Z\r\n")
                .contains("DTSTAMP:20261212T080000Z\r\n").contains("SUMMARY:Point d'étape\r\n")
                .contains("URL:https://meet.jit.si/yougc-1\r\n").contains("STATUS:CONFIRMED\r\n");
        assertThat(ics.replace("\r\n", "")).doesNotContain("\n");
    }

    @Test
    void specialCharactersAreEscapedAndACancelledEventSaysSo() {
        String ics = IcsWriter.event("x", "A, B; C\\D", "ligne 1\nligne 2", "https://x.test/r", START, START.plusSeconds(900), true, START);

        assertThat(ics).contains("SUMMARY:A\\, B\\; C\\\\D\r\n").contains("ligne 1\\nligne 2").contains("STATUS:CANCELLED\r\n");
    }

    @Test
    void longLinesAreFoldedAtSeventyFiveBytesWithoutSplittingACharacter() {
        String ics = IcsWriter.event("x", "é".repeat(120), null, "https://x.test/r", START, START.plusSeconds(900), false, START);

        for (String line : ics.split("\r\n")) {
            assertThat(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).as(line).isLessThanOrEqualTo(75);
        }
        // une fois « dépliée » (CRLF + espace retirés), la ligne retrouve son texte entier
        assertThat(ics.replace("\r\n ", "")).contains("SUMMARY:" + "é".repeat(120) + "\r\n");
    }
}
