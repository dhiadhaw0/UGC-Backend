package com.yougc.util;

import com.yougc.enums.UsageScope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ContractRendererTest {

    private static ContractRenderer.Terms terms(String language, Set<UsageScope> scopes, List<String> countries, boolean perpetual,
                                                Integer months, int exclusivity, String fee, String currency) {
        return new ContractRenderer.Terms(language, "Atlas", "Lina", "Lookbook", scopes, countries, perpetual, months, exclusivity,
                null, new BigDecimal(fee), currency, LocalDate.of(2026, 12, 12));
    }

    @Test
    void everyVariableIsReplacedInFrenchAndEnglish() {
        String template = "{{BRAND_NAME}}|{{CREATOR_NAME}}|{{BOOKING_TITLE}}|{{USAGE_SCOPES}}|{{TERRITORY}}|{{USAGE_DURATION}}|"
                + "{{EXCLUSIVITY}}|{{FEE}}|{{DATE}}";
        String fr = ContractRenderer.render(template, terms("fr", EnumSet.of(UsageScope.WEBSITE, UsageScope.SOCIAL), List.of("TN", "FR"),
                false, 12, 3, "800.000", "TND"));
        assertThat(fr).doesNotContain("{{").startsWith("Atlas|Lina|Lookbook|");
        assertThat(fr).contains("réseaux sociaux, site web").contains("TN, FR").contains("12 mois").contains("3 mois")
                .contains("800.000 TND").endsWith("2026-12-12");

        String en = ContractRenderer.render(template, terms("en", EnumSet.of(UsageScope.PAID_ADS), List.of(), true, null, 0,
                "50.00", "EUR"));
        assertThat(en).doesNotContain("{{").contains("paid online advertising").contains("worldwide").contains("without time limit")
                .contains("No exclusivity").contains("50.00 EUR");
    }

    @Test
    void unknownVariablesAreReported() {
        assertThat(ContractRenderer.unknownVariables("{{BRAND_NAME}} {{NOPE}} {{NOPE}} {{ALSO_BAD}}")).containsExactly("NOPE", "ALSO_BAD");
        assertThat(ContractRenderer.unknownVariables("rien à remplacer")).isEmpty();
    }

    @Test
    void theFeeKeepsTheDecimalsOfItsCurrencyAndNeverRounds() {
        assertThat(ContractRenderer.amount(new BigDecimal("12.340"), "TND")).isEqualTo("12.340 TND");
        assertThat(ContractRenderer.amount(new BigDecimal("12.30"), "EUR")).isEqualTo("12.30 EUR");
    }

    @Test
    void theFingerprintIsStableAndChangesWithAnyPartOfTheContract() {
        String base = ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 0, null,
                new BigDecimal("10.00"), "EUR", "Titre", "Texte");
        assertThat(ContractRenderer.sha256(base)).hasSize(64).isEqualTo(ContractRenderer.sha256(base));
        assertThat(ContractRenderer.sha256(base)).isEqualTo(ContractRenderer.sha256(ContractRenderer.canonical("b", "c", 1,
                EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte")));
        for (String changed : List.of(
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte modifié"),
                ContractRenderer.canonical("b", "c", 2, EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte"),
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE, UsageScope.PRINT), List.of(), true, null, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte"),
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of("TN"), true, null, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte"),
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of(), false, 6, 0, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte"),
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 3, null, new BigDecimal("10.00"), "EUR", "Titre", "Texte"),
                ContractRenderer.canonical("b", "c", 1, EnumSet.of(UsageScope.WEBSITE), List.of(), true, null, 0, null, new BigDecimal("11.00"), "EUR", "Titre", "Texte"))) {
            assertThat(ContractRenderer.sha256(changed)).isNotEqualTo(ContractRenderer.sha256(base));
        }
    }
}
