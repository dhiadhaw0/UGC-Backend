package com.yougc.service;

import com.yougc.enums.InvoiceKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Calcul de la TVA incluse dans la commission et numérotation des documents. */
class InvoiceMathTest {

    @Test
    void theVatIsExtractedFromTheCommissionAndTheTwoPartsAddUpExactly() {
        BigDecimal ttc = new BigDecimal("75.00");
        BigDecimal ht = InvoiceService.excludingVat(ttc, new BigDecimal("19"), "EUR");

        assertThat(ht).isEqualByComparingTo("63.03");
        assertThat(ht.add(ttc.subtract(ht))).isEqualByComparingTo(ttc);
    }

    @Test
    void theDinarKeepsThreeDecimals() {
        assertThat(InvoiceService.excludingVat(new BigDecimal("75.000"), new BigDecimal("19"), "TND"))
                .isEqualByComparingTo("63.025");
    }

    @Test
    void withoutVatTheCommissionIsTheSameBeforeAndAfterTax() {
        assertThat(InvoiceService.excludingVat(new BigDecimal("75.00"), BigDecimal.ZERO, "EUR"))
                .isEqualByComparingTo("75.00");
    }

    @Test
    void numbersAreSixDigitsAndPrefixedByKind() {
        assertThat(InvoiceService.format(InvoiceKind.COMMISSION_INVOICE, 2026, 1)).isEqualTo("FA-2026-000001");
        assertThat(InvoiceService.format(InvoiceKind.PAYOUT_STATEMENT, 2026, 123456)).isEqualTo("RV-2026-123456");
    }
}
