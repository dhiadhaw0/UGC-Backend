package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.dto.MarketplaceDtos.GigOrderView;
import com.yougc.dto.MarketplaceDtos.GigRequest;
import com.yougc.dto.MarketplaceDtos.GigView;
import com.yougc.dto.MarketplaceDtos.OrderGigRequest;
import com.yougc.dto.MarketplaceDtos.PackageRequest;
import com.yougc.dto.MarketplaceDtos.PackageView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Booking;
import com.yougc.entity.Creator;
import com.yougc.entity.Gig;
import com.yougc.entity.GigOrder;
import com.yougc.entity.GigPackage;
import com.yougc.enums.BookingSource;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.GigPackageTier;
import com.yougc.enums.GigStatus;
import com.yougc.enums.NotificationType;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.GigOrderRepository;
import com.yougc.repository.GigPackageRepository;
import com.yougc.repository.GigRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import com.yougc.util.SearchPatterns;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Services au forfait (« gigs ») : un créateur publie jusqu'à trois formules (prix, délai, révisions) ; une marque en
 * commande une en un clic. La commande fige le prix et crée la réservation directe : la marque paie, le créateur livre.
 */
@Service
public class GigService {

    private static final Set<String> SORTABLE = Set.of("createdAt", "title");

    private final GigRepository gigs;
    private final GigPackageRepository packages;
    private final GigOrderRepository orders;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final MarketplaceViews views;
    private final MarketplaceStateMachines machines;
    private final DirectBookingService directBookings;
    private final NotificationService notifications;
    private final IdempotencyService idempotency;

    public GigService(GigRepository gigs, GigPackageRepository packages, GigOrderRepository orders,
                      CreatorRepository creators, BrandProfileService brands, CreatorProfileService creatorProfiles,
                      MarketplaceViews views, MarketplaceStateMachines machines, DirectBookingService directBookings,
                      NotificationService notifications, IdempotencyService idempotency) {
        this.gigs = gigs;
        this.packages = packages;
        this.orders = orders;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.views = views;
        this.machines = machines;
        this.directBookings = directBookings;
        this.notifications = notifications;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------------ créateur

    /** Crée un brouillon : visible de son auteur seul tant qu'il n'est pas publié. */
    @Transactional
    public GigView create(Actor actor, GigRequest request) {
        requireCreator(actor);
        checkTiers(request.packages());
        Gig gig = gigs.saveAndFlush(new Gig(creatorProfiles.creatorIdOf(actor.userId()), request.title().trim(),
                request.description().trim(), request.role(), request.category()));
        request.packages().forEach(p -> packages.save(newPackage(gig.getId(), p)));
        packages.flush();
        return view(gig);
    }

    @Transactional
    public GigView update(Actor actor, UUID gigId, GigRequest request) {
        requireCreator(actor);
        checkTiers(request.packages());
        Gig gig = ownedLocked(actor, gigId);
        if (gig.getStatus() == GigStatus.ARCHIVED) {
            throw new ConflictException("GIG_ARCHIVED", "An archived service cannot be edited");
        }
        gig.edit(request.title().trim(), request.description().trim(), request.role(), request.category());
        Map<GigPackageTier, GigPackage> existing = packages.findByGigIdOrderByPriceAsc(gigId).stream()
                .collect(Collectors.toMap(GigPackage::getTier, Function.identity()));
        Set<GigPackageTier> wanted = request.packages().stream().map(PackageRequest::tier).collect(Collectors.toSet());
        existing.forEach((tier, p) -> {
            if (!wanted.contains(tier)) {
                p.markDeleted(Instant.now());
            }
        });
        for (PackageRequest p : request.packages()) {
            GigPackage current = existing.get(p.tier());
            if (current == null) {
                packages.save(newPackage(gigId, p));
            } else {
                current.edit(p.name().trim(), p.description().trim(), Currencies.checkedAmount(p.price(), Currencies.PLATFORM), p.deliveryDays(), p.revisions());
            }
        }
        gigs.flush();
        packages.flush();
        return view(gig);
    }

    @Transactional
    public GigView publish(Actor actor, UUID gigId) {
        requireCreator(actor);
        Gig gig = ownedLocked(actor, gigId);
        Creator creator = creators.findById(gig.getCreatorId()).orElseThrow();
        if (creator.getVerificationStatus() != VerificationStatus.VERIFIED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CREATOR_NOT_VERIFIED", "Only a verified creator can publish a service");
        }
        return change(gig, GigStatus.ACTIVE);
    }

    @Transactional
    public GigView pause(Actor actor, UUID gigId) {
        requireCreator(actor);
        return change(ownedLocked(actor, gigId), GigStatus.PAUSED);
    }

    @Transactional
    public GigView archive(Actor actor, UUID gigId) {
        requireCreator(actor);
        return change(ownedLocked(actor, gigId), GigStatus.ARCHIVED);
    }

    private GigView change(Gig gig, GigStatus to) {
        machines.transition(gig, to);
        gigs.flush();
        return view(gig);
    }

    @Transactional(readOnly = true)
    public PageResponse<GigView> mine(Actor actor, GigStatus status, Pageable pageable) {
        requireCreator(actor);
        UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Gig> page = status == null ? gigs.findByCreatorId(creatorId, safe) : gigs.findByCreatorIdAndStatus(creatorId, status, safe);
        return page(page);
    }

    // ------------------------------------------------------------------ catalogue

    /** Services publiés de créateurs vérifiés ; filtres : rôle, catégorie, texte, prix maximum de la formule d'entrée, créateur. */
    @Transactional(readOnly = true)
    public PageResponse<GigView> browse(CreativeRole role, ProductionCategory category, String q, BigDecimal maxPrice,
                                        UUID creatorId, Pageable pageable) {
        String like = SearchPatterns.contains(q);
        Specification<Gig> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("status"), GigStatus.ACTIVE));
            Subquery<UUID> verified = query.subquery(UUID.class);
            Root<Creator> c = verified.from(Creator.class);
            verified.select(c.get("id")).where(cb.equal(c.get("verificationStatus"), VerificationStatus.VERIFIED));
            p.add(root.get("creatorId").in(verified));
            if (role != null) {
                p.add(cb.equal(root.get("role"), role));
            }
            if (category != null) {
                p.add(cb.equal(root.get("category"), category));
            }
            if (creatorId != null) {
                p.add(cb.equal(root.get("creatorId"), creatorId));
            }
            if (like != null) {
                p.add(cb.or(cb.like(cb.lower(root.get("title")), like, SearchPatterns.ESCAPE),
                        cb.like(cb.lower(root.get("description")), like, SearchPatterns.ESCAPE)));
            }
            if (maxPrice != null) {
                Subquery<UUID> cheap = query.subquery(UUID.class);
                Root<GigPackage> gp = cheap.from(GigPackage.class);
                cheap.select(gp.get("gigId")).where(cb.lessThanOrEqualTo(gp.<BigDecimal>get("price"), maxPrice));
                p.add(root.get("id").in(cheap));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        return page(gigs.findAll(spec, safe));
    }

    /** Un service publié est visible de tous ; un brouillon, une pause ou une archive de son auteur et de l'admin seulement. */
    @Transactional(readOnly = true)
    public GigView get(Actor actor, UUID gigId) {
        Gig gig = gigs.findById(gigId).orElseThrow(() -> new ResourceNotFoundException("service", gigId));
        boolean owner = actor.isCreator() && gig.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId()));
        if (gig.getStatus() != GigStatus.ACTIVE && !owner && !actor.isAdmin()) {
            throw new ResourceNotFoundException("service", gigId);
        }
        return view(gig);
    }

    // ------------------------------------------------------------------ commande

    @Transactional
    public GigOrderView order(Actor actor, UUID gigId, OrderGigRequest request, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand can order a service");
        }
        String hash = IdempotencyService.hashOf(gigId, request.packageId(), request.requirements());
        return idempotency.execute(actor.userId(), "gig.order", idempotencyKey, hash, GigOrderView.class, () -> {
            Gig gig = gigs.findById(gigId).orElseThrow(() -> new ResourceNotFoundException("service", gigId));
            Creator creator = creators.findById(gig.getCreatorId()).orElseThrow();
            if (gig.getStatus() != GigStatus.ACTIVE || creator.getVerificationStatus() != VerificationStatus.VERIFIED) {
                throw new ConflictException("GIG_NOT_AVAILABLE", "This service is not available for orders");
            }
            GigPackage pack = packages.findByIdAndGigId(request.packageId(), gigId)
                    .orElseThrow(() -> new ResourceNotFoundException("package", request.packageId()));
            UUID brandId = brands.brandIdOf(actor.userId());
            GigOrder order = orders.saveAndFlush(new GigOrder(gigId, pack.getId(), brandId, creator.getId(), pack.getPrice(),
                    pack.getDeliveryDays(), blankToNull(request.requirements())));
            Booking booking = directBookings.create(brandId, creator.getId(), gig.getRole(), pack.getPrice(), gig.getTitle(),
                    pack.getDeliveryDays(), BookingSource.GIG, order.getId(), actor.userId());
            order.linkBooking(booking.getId());
            orders.flush();
            notifications.notify(creator.getUserId(), NotificationType.GIG_ORDER_RECEIVED, gig.getTitle(),
                    Map.of("gigId", gigId.toString(), "bookingId", booking.getId().toString()));
            return new GigOrderView(order.getId(), gigId, pack.getId(), booking.getId(), order.getPrice(), order.getCurrency(),
                    order.getDeliveryDays(), order.getCreatedAt());
        });
    }

    // ------------------------------------------------------------------ vues

    private PageResponse<GigView> page(Page<Gig> page) {
        List<Gig> content = page.getContent();
        Set<UUID> ids = content.stream().map(Gig::getId).collect(Collectors.toSet());
        Map<UUID, List<GigPackage>> byGig = packages.findByGigIdIn(ids).stream().collect(Collectors.groupingBy(GigPackage::getGigId));
        Map<UUID, MarketplaceCreatorView> byCreator = views.creatorSummaries(content.stream().map(Gig::getCreatorId).collect(Collectors.toSet()));
        return PageResponse.from(page, g -> toView(g, byCreator.get(g.getCreatorId()), byGig.getOrDefault(g.getId(), List.of())));
    }

    private GigView view(Gig gig) {
        return toView(gig, views.summary(creators.findById(gig.getCreatorId()).orElseThrow()),
                packages.findByGigIdOrderByPriceAsc(gig.getId()));
    }

    private GigView toView(Gig g, MarketplaceCreatorView creator, List<GigPackage> packs) {
        List<PackageView> list = packs.stream().sorted(Comparator.comparing(GigPackage::getPrice))
                .map(p -> new PackageView(p.getId(), p.getTier(), p.getName(), p.getDescription(), p.getPrice(), p.getCurrency(),
                        p.getDeliveryDays(), p.getRevisions())).toList();
        BigDecimal from = list.isEmpty() ? null : list.get(0).price();
        return new GigView(g.getId(), creator, g.getTitle(), g.getDescription(), g.getRole(), g.getCategory(), g.getStatus(),
                list, from, DirectBookingService.CURRENCY, orders.countByGigId(g.getId()), g.getCreatedAt());
    }

    // ------------------------------------------------------------------ contrôles

    private Gig ownedLocked(Actor actor, UUID gigId) {
        return gigs.findByIdForUpdate(gigId)
                .filter(g -> g.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("service", gigId));
    }

    private static GigPackage newPackage(UUID gigId, PackageRequest p) {
        return new GigPackage(gigId, p.tier(), p.name().trim(), p.description().trim(), Currencies.checkedAmount(p.price(), Currencies.PLATFORM), p.deliveryDays(), p.revisions());
    }

    private static void checkTiers(List<PackageRequest> list) {
        Set<GigPackageTier> tiers = EnumSet.noneOf(GigPackageTier.class);
        for (PackageRequest p : list) {
            if (!tiers.add(p.tier())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Each package tier can appear only once");
            }
        }
    }

    private static void requireCreator(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a creator can do this");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
