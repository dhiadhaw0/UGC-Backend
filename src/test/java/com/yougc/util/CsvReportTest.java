package com.yougc.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvReportTest {

    @Test
    void cellsThatCouldBeExecutedAsFormulasAreDefused() {
        assertThat(CsvReport.escape("=HYPERLINK(\"http://evil\")")).isEqualTo("\"'=HYPERLINK(\"\"http://evil\"\")\"");
        assertThat(CsvReport.escape("+33612345678")).isEqualTo("'+33612345678");
        assertThat(CsvReport.escape("-2+3")).isEqualTo("'-2+3");
        assertThat(CsvReport.escape("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(CsvReport.escape("\t=1")).startsWith("'");
    }

    @Test
    void ordinaryTextIsKeptAndSpecialCharactersAreQuoted() {
        assertThat(CsvReport.escape("Léa Martin")).isEqualTo("Léa Martin");
        assertThat(CsvReport.escape("Martin, Léa")).isEqualTo("\"Martin, Léa\"");
        assertThat(CsvReport.escape("dit \"bonjour\"")).isEqualTo("\"dit \"\"bonjour\"\"\"");
        assertThat(CsvReport.escape("deux\nlignes")).isEqualTo("\"deux\nlignes\"");
        assertThat(CsvReport.escape(null)).isEmpty();
        assertThat(CsvReport.escape("")).isEmpty();
        assertThat(CsvReport.escape("a=b")).isEqualTo("a=b"); // seul le premier caractère compte
    }

    @Test
    void rowsAreCrlfTerminatedUtf8() {
        byte[] bytes = new CsvReport().row(List.of("a", "é")).row(List.of("1", "2")).bytes();
        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("a,é\r\n1,2\r\n");
        assertThat(CsvReport.number(null)).isEmpty();
        assertThat(CsvReport.number(new java.math.BigDecimal("12.50"))).isEqualTo("12.50");
    }
}
