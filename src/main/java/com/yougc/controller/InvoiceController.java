package com.yougc.controller;

import com.yougc.dto.InvoiceDtos.BillingProfileRequest;
import com.yougc.dto.InvoiceDtos.BillingProfileView;
import com.yougc.dto.InvoiceDtos.InvoiceView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.InvoiceKind;
import com.yougc.security.CurrentUser;
import com.yougc.service.InvoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Invoices", description = "Factures de commission, relevés de paiement et identité de facturation")
public class InvoiceController {

    private final InvoiceService invoices;

    public InvoiceController(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @GetMapping("/invoices")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Mes factures de commission et relevés de paiement (du plus récent au plus ancien)")
    public PageResponse<InvoiceView> myInvoices(@RequestParam(required = false) InvoiceKind kind,
                                                @ParameterObject Pageable pageable) {
        return invoices.mine(CurrentUser.actor(), kind, pageable);
    }

    @GetMapping("/invoices/{invoiceId}/pdf")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Un document en PDF (destinataire ou admin ; 404 pour un tiers)")
    public ResponseEntity<byte[]> invoicePdf(@PathVariable UUID invoiceId) {
        InvoiceService.Pdf pdf = invoices.pdf(CurrentUser.actor(), invoiceId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.filename()).build().toString())
                .body(pdf.bytes());
    }

    @GetMapping("/me/billing-profile")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Mon identité de facturation (nom légal, matricule fiscal, adresse) ; 404 tant qu'elle n'est pas saisie")
    public BillingProfileView myBillingProfile() {
        return invoices.myBillingProfile(CurrentUser.actor());
    }

    @PutMapping("/me/billing-profile")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Enregistre mon identité de facturation (copiée sur les prochains documents ; les anciens ne changent pas)")
    public BillingProfileView saveBillingProfile(@Valid @RequestBody BillingProfileRequest request) {
        return invoices.saveBillingProfile(CurrentUser.actor(), request);
    }

    @GetMapping("/admin/invoices")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tous les documents émis, filtrés par type et par année")
    public PageResponse<InvoiceView> adminInvoices(@RequestParam(required = false) InvoiceKind kind,
                                                   @RequestParam(required = false) Integer year,
                                                   @ParameterObject Pageable pageable) {
        return invoices.all(CurrentUser.actor(), kind, year, pageable);
    }
}
