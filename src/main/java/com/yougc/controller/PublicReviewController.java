package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.PublicReviewDtos.PublicReviewView;
import com.yougc.dto.PublicReviewDtos.ReviewReplyRequest;
import com.yougc.security.CurrentUser;
import com.yougc.service.PublicReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "public-reviews")
public class PublicReviewController {

    private final PublicReviewService reviews;

    public PublicReviewController(PublicReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/creators/{creatorId}/reviews")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Avis reçus par un créateur (profil visible seulement), du plus récent au plus ancien, avec sa réponse")
    public PageResponse<PublicReviewView> creatorReviews(@PathVariable UUID creatorId, @ParameterObject Pageable pageable) {
        return reviews.ofCreator(CurrentUser.actor(), creatorId, pageable);
    }

    @GetMapping("/brands/{brandId}/reviews")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Avis reçus par une marque (donnés par les créateurs), du plus récent au plus ancien, avec sa réponse")
    public PageResponse<PublicReviewView> brandReviews(@PathVariable UUID brandId, @ParameterObject Pageable pageable) {
        return reviews.ofBrand(CurrentUser.actor(), brandId, pageable);
    }

    @PostMapping("/reviews/{reviewId}/reply")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Répond une fois à un avis reçu (créateur ou marque évalué ; 409 REVIEW_ALREADY_REPLIED ensuite)")
    public PublicReviewView replyToReview(@PathVariable UUID reviewId, @Valid @RequestBody ReviewReplyRequest request) {
        return reviews.reply(CurrentUser.actor(), reviewId, request.reply());
    }
}
