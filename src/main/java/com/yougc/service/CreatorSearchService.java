package com.yougc.service;

import com.yougc.dto.Commands.CreatorSearchCriteria;
import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.CreatorSummaryView;
import com.yougc.entity.Creator;
import com.yougc.entity.CreatorAvailability;
import com.yougc.enums.AvailabilityKind;
import com.yougc.enums.VerificationStatus;
import com.yougc.mapper.ProfileMapper;
import com.yougc.repository.CreatorRepository;
import com.yougc.util.PageRequests;
import com.yougc.enums.CreatorBadge;
import com.yougc.enums.Sector;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Recherche de créateurs (mode BUILD) : filtres rôle, pays, palier, tarif, disponibilité, texte. */
@Service
public class CreatorSearchService {

    static final Set<String> SORTABLE = Set.of("ratingAvg", "rateMin", "rateMax", "experienceYears", "createdAt", "displayName");

    private final CreatorRepository creators;
    private final ProfileMapper mapper;
    private final CreatorCovers covers;

    public CreatorSearchService(CreatorRepository creators, ProfileMapper mapper, CreatorCovers covers) {
        this.creators = creators;
        this.mapper = mapper;
        this.covers = covers;
    }

    /** Seuls les créateurs VERIFIED et non supprimés sont visibles. */
    @Transactional(readOnly = true)
    public PageResponse<CreatorSummaryView> search(CreatorSearchCriteria criteria, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "ratingAvg"), "id");
        Page<Creator> page = creators.findAll(toSpecification(criteria), safe);
        return covers.attach(PageResponse.from(page, mapper::toSummary));
    }

    static Specification<Creator> toSpecification(CreatorSearchCriteria c) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("verificationStatus"), VerificationStatus.VERIFIED));
            where.add(cb.isNull(root.get("deletedAt")));

            if (c.role() != null) {
                where.add(cb.or(cb.equal(root.get("primaryRole"), c.role()),
                        cb.isMember(c.role(), root.get("secondaryRoles"))));
            }
            if (c.country() != null && !c.country().isBlank()) {
                where.add(cb.equal(root.get("country"), c.country().trim().toUpperCase(Locale.ROOT)));
            }
            if (c.budgetTier() != null) {
                where.add(cb.equal(root.get("budgetTier"), c.budgetTier()));
            }
            // La fourchette du créateur [rateMin, rateMax] doit chevaucher la fourchette demandée.
            if (c.maxRate() != null) {
                where.add(cb.lessThanOrEqualTo(root.get("rateMin"), c.maxRate()));
            }
            if (c.minRate() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("rateMax"), c.minRate()));
            }
            if (Boolean.TRUE.equals(c.available())) {
                where.add(cb.isTrue(root.get("available")));
            }
            if (c.availableFrom() != null || c.availableTo() != null) {
                LocalDate from = c.availableFrom() != null ? c.availableFrom() : c.availableTo();
                LocalDate to = c.availableTo() != null ? c.availableTo() : c.availableFrom();
                Subquery<Long> blocked = query.subquery(Long.class);
                Root<CreatorAvailability> a = blocked.from(CreatorAvailability.class);
                blocked.select(cb.literal(1L)).where(
                        cb.equal(a.get("creatorId"), root.get("id")),
                        cb.equal(a.get("kind"), AvailabilityKind.BLOCKED),
                        cb.lessThanOrEqualTo(a.get("startDate"), to),
                        cb.greaterThanOrEqualTo(a.get("endDate"), from));
                where.add(cb.not(cb.exists(blocked)));
            }
            if (c.q() != null && !c.q().isBlank()) {
                String like = "%" + escape(c.q().trim().toLowerCase(Locale.ROOT)) + "%";
                where.add(cb.or(
                        cb.like(cb.lower(root.get("displayName")), like, '\\'),
                        cb.like(cb.lower(root.get("username")), like, '\\'),
                        cb.like(cb.lower(root.get("location")), like, '\\'),
                        cb.like(cb.lower(root.get("bio")), like, '\\'),
                        skillLike(query, cb, root, like)));
            }
            if (c.skill() != null && !c.skill().isBlank()) {
                where.add(skillLike(query, cb, root, "%" + escape(c.skill().trim().toLowerCase(Locale.ROOT)) + "%"));
            }
            if (c.language() != null && !c.language().isBlank()) {
                where.add(cb.isMember(c.language(), root.<Set<String>>get("languages")));
            }
            if (c.sector() != null) {
                where.add(cb.isMember(c.sector(), root.<Set<Sector>>get("sectors")));
            }
            if (c.badge() != null) {
                where.add(cb.isMember(c.badge(), root.<Set<CreatorBadge>>get("badges")));
            }
            if (c.maxTurnaroundDays() != null) {
                // un créateur sans délai déclaré ne répond pas à « livre en N jours au plus »
                where.add(cb.lessThanOrEqualTo(root.<Integer>get("turnaroundDays"), c.maxTurnaroundDays()));
            }
            if (c.minRating() != null) {
                where.add(cb.greaterThan(root.<Integer>get("ratingCount"), 0));
                where.add(cb.greaterThanOrEqualTo(root.<BigDecimal>get("ratingAvg"), c.minRating()));
            }
            return cb.and(where.toArray(new Predicate[0]));
        };
    }

    /** Une compétence du créateur contient le texte (sous-requête : pas de jointure, la pagination reste exacte). */
    private static Predicate skillLike(CriteriaQuery<?> query, CriteriaBuilder cb, Root<Creator> root, String like) {
        Subquery<Long> sq = query.subquery(Long.class);
        Root<Creator> other = sq.from(Creator.class);
        Join<Creator, String> skill = other.join("skills");
        sq.select(cb.literal(1L)).where(cb.equal(other.get("id"), root.get("id")),
                cb.like(cb.lower(skill), like, '\\'));
        return cb.exists(sq);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
