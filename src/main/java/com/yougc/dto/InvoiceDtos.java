package com.yougc.dto;

import com.yougc.enums.InvoiceKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Factures de commission et relevés (phase E1). Les montants sont ceux figés à l'émission : l'app n'en calcule aucun. */
public final class InvoiceDtos {

    private InvoiceDtos() {
    }

    public record InvoiceView(UUID id, String number, InvoiceKind kind, Instant issuedAt, String currency,
                              BigDecimal gross, BigDecimal commissionTtc, BigDecimal commissionHt,
                              BigDecimal vatPercent, BigDecimal vatAmount, BigDecimal netPaid,
                              BigDecimal withholdingPercent, BigDecimal withholdingAmount, String description,
                              String issuerName, String issuerTaxId, String recipientName, String recipientTaxId,
                              String recipientAddress,
                              UUID bookingId, UUID ugcCampaignId) {
    }

    public record BillingProfileView(String legalName, String taxId, String address, String country) {
    }

    public record BillingProfileRequest(@NotBlank @Size(max = 200) String legalName,
                                        @Size(max = 40) String taxId,
                                        @NotBlank @Size(max = 400) String address,
                                        @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$", message = "two-letter country code") String country) {
    }
}
