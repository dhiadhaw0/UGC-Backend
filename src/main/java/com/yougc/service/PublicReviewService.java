package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.PublicReviewDtos.PublicReviewView;
import com.yougc.entity.Brand;
import com.yougc.entity.Creator;
import com.yougc.entity.Review;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.ReviewRepository;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Avis visibles sur le profil public d'un créateur ou d'une marque, et réponse de la personne évaluée.
 * Un avis n'est lisible que si le profil l'est (créateur vérifié, ou son propriétaire, ou un admin).
 */
@Service
public class PublicReviewService {

    static final Set<String> SORTABLE = Set.of("createdAt", "rating");

    private final ReviewRepository reviews;
    private final CreatorRepository creators;
    private final BrandRepository brands;
    private final Clock clock;

    public PublicReviewService(ReviewRepository reviews, CreatorRepository creators, BrandRepository brands, Clock clock) {
        this.reviews = reviews;
        this.creators = creators;
        this.brands = brands;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicReviewView> ofCreator(Actor actor, UUID creatorId, Pageable pageable) {
        Creator creator = creators.findById(creatorId)
                .filter(c -> c.getVerificationStatus() == VerificationStatus.VERIFIED
                        || actor.isAdmin() || c.getUserId().equals(actor.userId()))
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
        Page<Review> page = reviews.findByRevieweeId(creator.getUserId(), sanitize(pageable));
        // l'auteur d'un avis sur un créateur est une marque
        Map<UUID, String> names = brands.findByUserIdIn(page.stream().map(Review::getReviewerId).toList()).stream()
                .collect(Collectors.toMap(Brand::getUserId, Brand::getCompanyName, (a, b) -> a));
        return PageResponse.from(page, r -> view(r, names, actor));
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicReviewView> ofBrand(Actor actor, UUID brandId, Pageable pageable) {
        Brand brand = brands.findById(brandId).orElseThrow(() -> new ResourceNotFoundException("brand", brandId));
        Page<Review> page = reviews.findByRevieweeId(brand.getUserId(), sanitize(pageable));
        // l'auteur d'un avis sur une marque est un créateur
        Map<UUID, String> names = creators.findByUserIdIn(page.stream().map(Review::getReviewerId).toList()).stream()
                .collect(Collectors.toMap(Creator::getUserId, Creator::getDisplayName, (a, b) -> a));
        return PageResponse.from(page, r -> view(r, names, actor));
    }

    /** Réponse unique et définitive de la personne évaluée. Un tiers reçoit 404 : l'avis ne lui est pas révélé. */
    @Transactional
    public PublicReviewView reply(Actor actor, UUID reviewId, String text) {
        Review review = reviews.findById(reviewId)
                .filter(r -> r.getRevieweeId().equals(actor.userId()))
                .orElseThrow(() -> new ResourceNotFoundException("review", reviewId));
        if (review.getReply() != null) {
            throw new ConflictException("REVIEW_ALREADY_REPLIED", "You already replied to this review");
        }
        review.reply(text.trim(), clock.instant());
        reviews.saveAndFlush(review);
        Map<UUID, String> names = nameOf(review);
        return view(review, names, actor);
    }

    private Map<UUID, String> nameOf(Review review) {
        UUID reviewer = review.getReviewerId();
        Map<UUID, String> names = new java.util.HashMap<>();
        brands.findByUserId(reviewer).ifPresent(b -> names.put(reviewer, b.getCompanyName()));
        creators.findByUserId(reviewer).ifPresent(c -> names.put(reviewer, c.getDisplayName()));
        return names;
    }

    private static Pageable sanitize(Pageable pageable) {
        return PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
    }

    private static PublicReviewView view(Review r, Map<UUID, String> names, Actor actor) {
        return new PublicReviewView(r.getId(), r.getRating(), r.getComment(), names.getOrDefault(r.getReviewerId(), ""),
                r.getCreatedAt(), r.getReply(), r.getRepliedAt(),
                r.getReply() == null && r.getRevieweeId().equals(actor.userId()));
    }
}
