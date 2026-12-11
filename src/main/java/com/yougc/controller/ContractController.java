package com.yougc.controller;

import com.yougc.dto.ContractDtos.ContractCreateRequest;
import com.yougc.dto.ContractDtos.ContractDeclineRequest;
import com.yougc.dto.ContractDtos.ContractSignRequest;
import com.yougc.dto.ContractDtos.ContractSummaryView;
import com.yougc.dto.ContractDtos.ContractTerms;
import com.yougc.dto.ContractDtos.ContractView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ContractService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Contrats de cession des droits d'utilisation d'une réservation (un par créateur de l'équipe). */
@RestController
@RequestMapping("/api/v1/bookings/{bookingId}/project/contracts")
@Tag(name = "project contracts")
public class ContractController {

    private final ContractService contracts;

    public ContractController(ContractService contracts) {
        this.contracts = contracts;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Contrats de la réservation (un créateur ne voit que les siens)")
    public List<ContractSummaryView> projectContracts(@PathVariable UUID bookingId) {
        return contracts.list(CurrentUser.actor(), bookingId);
    }

    @GetMapping("/{contractId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Un contrat : texte, conditions, signatures et empreinte (404 pour le contrat d'un autre créateur)")
    public ContractView projectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId) {
        return contracts.get(CurrentUser.actor(), bookingId, contractId);
    }

    @PostMapping
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Prépare un brouillon pour un créateur de l'équipe, depuis un modèle actif (409 s'il existe déjà un contrat vivant)")
    public ContractView createProjectContract(@PathVariable UUID bookingId, @Valid @RequestBody ContractCreateRequest request) {
        return contracts.create(CurrentUser.actor(), bookingId, request);
    }

    @PutMapping("/{contractId}")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Modifie les conditions d'un brouillon (le texte est rendu à nouveau depuis le modèle)")
    public ContractView updateProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId,
                                              @Valid @RequestBody ContractTerms request) {
        return contracts.update(CurrentUser.actor(), bookingId, contractId, request);
    }

    @DeleteMapping("/{contractId}")
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un brouillon")
    public void deleteProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId) {
        contracts.delete(CurrentUser.actor(), bookingId, contractId);
    }

    @PostMapping("/{contractId}/propose")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque signe et propose le contrat : le contenu est gelé avec son empreinte SHA-256")
    public ContractView proposeProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId,
                                               @Valid @RequestBody ContractSignRequest request) {
        return contracts.propose(CurrentUser.actor(), bookingId, contractId, request);
    }

    @PostMapping("/{contractId}/withdraw")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Retire une proposition non encore signée : on peut en préparer une nouvelle version")
    public ContractView withdrawProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId) {
        return contracts.withdraw(CurrentUser.actor(), bookingId, contractId);
    }

    @PostMapping("/{contractId}/sign")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le créateur signe son contrat (nom saisi et acceptation explicite) ; 409 CONTRACT_TAMPERED si le contenu a changé")
    public ContractView signProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId,
                                            @Valid @RequestBody ContractSignRequest request) {
        return contracts.sign(CurrentUser.actor(), bookingId, contractId, request);
    }

    @PostMapping("/{contractId}/decline")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le créateur refuse son contrat avec un motif")
    public ContractView declineProjectContract(@PathVariable UUID bookingId, @PathVariable UUID contractId,
                                               @Valid @RequestBody ContractDeclineRequest request) {
        return contracts.decline(CurrentUser.actor(), bookingId, contractId, request);
    }

    @GetMapping("/{contractId}/pdf")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Le contrat en PDF (texte, signatures, empreinte)")
    public ResponseEntity<byte[]> projectContractPdf(@PathVariable UUID bookingId, @PathVariable UUID contractId) {
        ContractService.Pdf pdf = contracts.pdf(CurrentUser.actor(), bookingId, contractId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.filename()).build().toString())
                .body(pdf.bytes());
    }
}
