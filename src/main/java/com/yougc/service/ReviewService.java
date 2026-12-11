package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.AdminDtos.ReviewRequest;
import com.yougc.dto.AdminDtos.ReviewView;
import com.yougc.entity.Creator;
import com.yougc.entity.Review;
import com.yougc.enums.BookingStatus;
import com.yougc.event.DeliveryEvents.ReviewPostedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.ReviewRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

/**
 * Avis croisés après COMPLETED : la marque note chaque créateur de l'équipe, chaque créateur note la marque.
 * La note d'un créateur alimente son {@code rating_avg} (donc son classement dans le matching).
 */
@Service
public class ReviewService {

    private final ReviewRepository reviews;
    private final BookingService bookings;
    private final CreatorRepository creators;
    private final ApplicationEventPublisher events;

    public ReviewService(ReviewRepository reviews, BookingService bookings, CreatorRepository creators,
                         ApplicationEventPublisher events) {
        this.reviews = reviews;
        this.bookings = bookings;
        this.creators = creators;
        this.events = events;
    }

    @Transactional
    public ReviewView post(Actor actor, UUID bookingId, ReviewRequest request) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand and the creators review a booking");
        }
        var booking = bookings.requireAccess(actor, bookingId);
        if (booking.getStatus() != BookingStatus.COMPLETED) {
            throw new ConflictException("BOOKING_NOT_COMPLETED", "Reviews are open once the booking is COMPLETED");
        }
        BookingService.Participants participants = bookings.participantsOf(bookingId);
        UUID reviewee;
        if (actor.isBrand()) {
            if (request.creatorId() == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "creatorId is required: which creator are you reviewing?");
            }
            Creator creator = creators.findById(request.creatorId())
                    .filter(c -> participants.creatorUserIds().contains(c.getUserId()))
                    .orElseThrow(() -> new ResourceNotFoundException("creator of this booking", request.creatorId()));
            reviewee = creator.getUserId();
        } else {
            if (!participants.creatorUserIds().contains(actor.userId())) {
                throw new ResourceNotFoundException("booking", bookingId); // un créateur qui a refusé n'évalue pas
            }
            reviewee = participants.brandUserId();
        }
        if (reviews.existsByBookingIdAndReviewerIdAndRevieweeId(bookingId, actor.userId(), reviewee)) {
            throw new ConflictException("REVIEW_ALREADY_POSTED", "You already reviewed this participant for this booking");
        }
        Review saved = reviews.saveAndFlush(new Review(bookingId, actor.userId(), reviewee, request.rating(), request.comment()));
        if (actor.isBrand()) {
            refreshCreatorRating(reviewee);
        }
        events.publishEvent(new ReviewPostedEvent(bookingId, reviewee, request.rating()));
        return new ReviewView(saved.getId(), bookingId, saved.getReviewerId(), saved.getRevieweeId(), saved.getRating(),
                saved.getComment(), saved.getCreatedAt(), saved.getReply(), saved.getRepliedAt());
    }

    /**
     * Avis d'un booking visibles par l'appelant : ceux qu'il a écrits ou reçus (l'admin voit tout). Un avis d'un autre
     * participant sur un tiers n'est pas exposé.
     */
    @Transactional(readOnly = true)
    public List<ReviewView> listForBooking(Actor actor, UUID bookingId) {
        bookings.requireAccess(actor, bookingId);
        return reviews.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(r -> actor.isAdmin() || r.getReviewerId().equals(actor.userId()) || r.getRevieweeId().equals(actor.userId()))
                .map(r -> new ReviewView(r.getId(), bookingId, r.getReviewerId(), r.getRevieweeId(), r.getRating(),
                        r.getComment(), r.getCreatedAt(), r.getReply(), r.getRepliedAt()))
                .toList();
    }

    private void refreshCreatorRating(UUID creatorUserId) {
        creators.findByUserId(creatorUserId).ifPresent(c -> c.applyRating(
                BigDecimal.valueOf(reviews.averageRatingOf(creatorUserId)).setScale(2, RoundingMode.HALF_UP),
                (int) reviews.countByRevieweeId(creatorUserId)));
    }
}
