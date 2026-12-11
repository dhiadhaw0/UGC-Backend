package com.yougc.controller;

import com.yougc.dto.MarketplaceDtos.QuoteOfferRequest;
import com.yougc.dto.MarketplaceDtos.QuoteRequest;
import com.yougc.dto.MarketplaceDtos.QuoteView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.QuoteStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.QuoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Devis sur mesure : demande de la marque, offre du créateur, négociation dans la conversation du devis. */
@RestController
@RequestMapping("/api/v1/quotes")
@Tag(name = "quotes")
public class QuoteController {

    private final QuoteService quotes;

    public QuoteController(QuoteService quotes) {
        this.quotes = quotes;
    }

    @PostMapping
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Demande un devis à un créateur vérifié : une conversation s'ouvre pour négocier")
    public QuoteView requestQuote(@Valid @RequestBody QuoteRequest request) {
        return quotes.request(CurrentUser.actor(), request);
    }

    @GetMapping
    @Operation(summary = "Mes devis (marque : ceux que j'ai demandés ; créateur : ceux que j'ai reçus)")
    public PageResponse<QuoteView> listQuotes(@RequestParam(required = false) QuoteStatus status, @ParameterObject Pageable pageable) {
        return quotes.list(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail d'un devis (la marque et le créateur concernés)")
    public QuoteView getQuote(@PathVariable UUID id) {
        return quotes.get(CurrentUser.actor(), id);
    }

    @PostMapping("/{id}/offer")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le créateur chiffre sa réponse (prix, délai, validité), ou la révise après discussion")
    public QuoteView offerQuote(@PathVariable UUID id, @Valid @RequestBody QuoteOfferRequest request) {
        return quotes.offer(CurrentUser.actor(), id, request);
    }

    @PostMapping("/{id}/accept")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque accepte l'offre : crée la réservation directe (en-tête Idempotency-Key obligatoire)")
    public QuoteView acceptQuote(@PathVariable UUID id,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return quotes.accept(CurrentUser.actor(), id, idempotencyKey);
    }

    @PostMapping("/{id}/decline")
    @Operation(summary = "Le créateur décline la demande ou l'offre ; la marque décline l'offre reçue")
    public QuoteView declineQuote(@PathVariable UUID id) {
        return quotes.decline(CurrentUser.actor(), id);
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque retire sa demande")
    public QuoteView withdrawQuote(@PathVariable UUID id) {
        return quotes.withdraw(CurrentUser.actor(), id);
    }
}
