package com.yougc.controller;

import com.yougc.dto.BookingDtos.BookingSummaryView;
import com.yougc.dto.BookingDtos.BookingView;
import com.yougc.dto.BookingDtos.CancelBookingRequest;
import com.yougc.dto.BookingDtos.CreateBookingRequest;
import com.yougc.dto.BookingDtos.StatusHistoryView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.BookingStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
@Tag(name = "booking")
public class BookingController {

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée le booking d'une équipe ou d'une proposition de campagne choisie (en-tête Idempotency-Key obligatoire)")
    public BookingView create(@Valid @RequestBody CreateBookingRequest request,
                              @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return bookings.createBooking(CurrentUser.actor(), request, idempotencyKey);
    }

    @GetMapping
    @Operation(summary = "Mes bookings (marque : les siens ; créateur : ceux où il est membre ; admin : tous) — paginés")
    public PageResponse<BookingSummaryView> list(@RequestParam(required = false) BookingStatus status,
                                                 @ParameterObject Pageable pageable) {
        return bookings.list(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail d'un booking (le créateur ne voit que son propre tarif)")
    public BookingView get(@PathVariable UUID id) {
        return bookings.get(CurrentUser.actor(), id);
    }

    @PostMapping("/{id}/members/{memberId}/accept")
    @Operation(summary = "Le créateur invité accepte son invitation")
    public BookingView accept(@PathVariable UUID id, @PathVariable UUID memberId) {
        return bookings.accept(CurrentUser.actor(), id, memberId);
    }

    @PostMapping("/{id}/members/{memberId}/decline")
    @Operation(summary = "Le créateur invité refuse : un remplaçant (même rôle, même palier) est cherché")
    public BookingView decline(@PathVariable UUID id, @PathVariable UUID memberId) {
        return bookings.decline(CurrentUser.actor(), id, memberId);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Annule le booking (depuis PENDING ou CONFIRMED)")
    public BookingView cancel(@PathVariable UUID id, @RequestBody(required = false) @Valid CancelBookingRequest request) {
        return bookings.cancel(CurrentUser.actor(), id, request == null ? null : request.reason());
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Historique des changements de statut")
    public List<StatusHistoryView> history(@PathVariable UUID id) {
        return bookings.history(CurrentUser.actor(), id);
    }
}
