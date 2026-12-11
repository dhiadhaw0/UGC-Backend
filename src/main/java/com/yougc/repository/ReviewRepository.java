package com.yougc.repository;

import com.yougc.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

    boolean existsByBookingIdAndReviewerIdAndRevieweeId(UUID bookingId, UUID reviewerId, UUID revieweeId);

    List<Review> findByBookingIdOrderByCreatedAtAsc(UUID bookingId);

    @Query("select coalesce(avg(r.rating), 0) from Review r where r.revieweeId = :userId")
    Double averageRatingOf(@Param("userId") UUID userId);

    long countByRevieweeId(UUID revieweeId);

    Page<Review> findByRevieweeId(UUID revieweeId, Pageable pageable);
}
