package com.yougc.repository;

import com.yougc.entity.Quote;
import com.yougc.enums.QuoteStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuoteRepository extends JpaRepository<Quote, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quote q where q.id = :id")
    Optional<Quote> findByIdForUpdate(@Param("id") UUID id);

    /** Offres encore {@code OFFERED} dont la validité est passée (à passer à {@code EXPIRED}). */
    @Query("select q.id from Quote q where q.status = com.yougc.enums.QuoteStatus.OFFERED and q.offerExpiresAt <= :now")
    List<UUID> findOverdueOfferIds(@Param("now") Instant now);

    Page<Quote> findByBrandId(UUID brandId, Pageable pageable);

    Page<Quote> findByBrandIdAndStatus(UUID brandId, QuoteStatus status, Pageable pageable);

    Page<Quote> findByCreatorId(UUID creatorId, Pageable pageable);

    Page<Quote> findByCreatorIdAndStatus(UUID creatorId, QuoteStatus status, Pageable pageable);
}
