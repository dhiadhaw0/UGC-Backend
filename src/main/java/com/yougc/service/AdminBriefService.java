package com.yougc.service;

import com.yougc.dto.MatchingDtos.AdminBriefView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Brief;
import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.repository.BriefRepository;
import com.yougc.util.PageRequests;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Back-office : briefs à traiter (typiquement SUBMITTED en mode CURATED). */
@Service
public class AdminBriefService {

    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt", "status");

    private final BriefRepository briefs;

    public AdminBriefService(BriefRepository briefs) {
        this.briefs = briefs;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminBriefView> list(BriefStatus status, BookingMode mode, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.ASC, "createdAt"), "id");
        Specification<Brief> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (status != null) {
                where.add(cb.equal(root.get("status"), status));
            }
            if (mode != null) {
                where.add(cb.equal(root.get("bookingMode"), mode));
            }
            return cb.and(where.toArray(new Predicate[0]));
        };
        return PageResponse.from(briefs.findAll(spec, safe), b -> new AdminBriefView(b.getId(), b.getBrandId(),
                b.getProductionTypeId(), b.getObjective(), b.getStyle(), b.getLocation(), b.getTimelineStart(),
                b.getTimelineEnd(), b.getBudgetTier(), b.getBudgetAmount(), b.getCampaignSize(), b.getBookingMode(),
                b.getStatus(), b.getCreatedAt()));
    }
}
