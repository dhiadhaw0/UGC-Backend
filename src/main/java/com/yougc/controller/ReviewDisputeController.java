package com.yougc.controller;

import com.yougc.dto.AdminDtos.DisputeView;
import com.yougc.dto.AdminDtos.OpenDisputeRequest;
import com.yougc.dto.AdminDtos.ReviewRequest;
import com.yougc.dto.AdminDtos.ReviewView;
import com.yougc.security.CurrentUser;
import com.yougc.service.DisputeService;
import com.yougc.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings/{bookingId}")
@Tag(name = "review-dispute")
public class ReviewDisputeController {

    private final ReviewService reviews;
    private final DisputeService disputes;

    public ReviewDisputeController(ReviewService reviews, DisputeService disputes) {
        this.reviews = reviews;
        this.disputes = disputes;
    }

    @PostMapping("/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Avis après COMPLETED : la marque note un créateur (creatorId), un créateur note la marque")
    public ReviewView review(@PathVariable UUID bookingId, @Valid @RequestBody ReviewRequest request) {
        return reviews.post(CurrentUser.actor(), bookingId, request);
    }

    @PostMapping("/disputes")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ouvre un litige (depuis IN_PROGRESS ou DELIVERED) : le booking passe DISPUTED et les fonds sont gelés")
    public DisputeView openDispute(@PathVariable UUID bookingId, @Valid @RequestBody OpenDisputeRequest request) {
        return disputes.open(CurrentUser.actor(), bookingId, request.reason());
    }
}
