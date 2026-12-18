package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.dto.MarketplaceDtos.QuoteOfferRequest;
import com.yougc.dto.MarketplaceDtos.QuoteRequest;
import com.yougc.dto.MarketplaceDtos.QuoteView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Booking;
import com.yougc.entity.Creator;
import com.yougc.entity.Quote;
import com.yougc.enums.BookingSource;
import com.yougc.enums.NotificationType;
import com.yougc.enums.QuoteStatus;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.QuoteRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Devis sur mesure. La marque décrit son besoin à un créateur (une conversation s'ouvre aussitôt : on y négocie) ;
 * le créateur répond par une offre (prix, délai, validité) qu'il peut réviser après discussion ; la marque l'accepte,
 * ce qui crée la réservation directe, ou la refuse. Une offre dont la validité est passée apparaît EXPIRED.
 */
@Service
public class QuoteService {

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);
    private static final Set<String> SORTABLE = Set.of("createdAt", "price");
    private static final int DEFAULT_VALID_DAYS = 7;

    private final QuoteRepository quotes;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final MarketplaceViews views;
    private final MarketplaceStateMachines machines;
    private final DirectBookingService directBookings;
    private final ChatService chat;
    private final NotificationService notifications;
    private final IdempotencyService idempotency;
    private final Clock clock;
    private final TransactionTemplate tx;

    public QuoteService(QuoteRepository quotes, CreatorRepository creators, BrandProfileService brands,
                        CreatorProfileService creatorProfiles, MarketplaceViews views, MarketplaceStateMachines machines,
                        DirectBookingService directBookings, ChatService chat, NotificationService notifications,
                        IdempotencyService idempotency, Clock clock, TransactionTemplate tx) {
        this.quotes = quotes;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.views = views;
        this.machines = machines;
        this.directBookings = directBookings;
        this.chat = chat;
        this.notifications = notifications;
        this.idempotency = idempotency;
        this.clock = clock;
        this.tx = tx;
    }

    @Transactional
    public QuoteView request(Actor actor, QuoteRequest request) {
        requireBrand(actor);
        Creator creator = creators.findById(request.creatorId())
                .filter(c -> c.getVerificationStatus() == VerificationStatus.VERIFIED)
                .orElseThrow(() -> new ResourceNotFoundException("creator", request.creatorId()));
        UUID brandId = brands.brandIdOf(actor.userId());
        Quote quote = quotes.saveAndFlush(new Quote(brandId, creator.getId(), request.title().trim(),
                request.description().trim(), Currencies.checkedAmount(request.budgetHint(), Currencies.PLATFORM)));
        UUID conversationId = chat.openQuoteConversation(quote.getId(), actor.userId(), creator.getUserId());
        notifications.notify(creator.getUserId(), NotificationType.QUOTE_REQUESTED, quote.getTitle(),
                Map.of("quoteId", quote.getId().toString(), "conversationId", conversationId.toString()));
        return view(quote, views.summary(creator), brandName(brandId));
    }

    /** Le créateur chiffre, ou rechiffre après discussion (la nouvelle offre remplace la précédente). */
    @Transactional
    public QuoteView offer(Actor actor, UUID quoteId, QuoteOfferRequest request) {
        requireCreator(actor);
        Quote quote = lockedOfCreator(actor, quoteId);
        machines.transition(quote, QuoteStatus.OFFERED);
        int days = request.validDays() == null ? DEFAULT_VALID_DAYS : request.validDays();
        quote.recordOffer(Currencies.checkedAmount(request.price(), Currencies.PLATFORM), request.deliveryDays(), blankToNull(request.message()),
                clock.instant().plus(Duration.ofDays(days)));
        quotes.flush();
        notifications.notify(brands.userIdOfBrand(quote.getBrandId()), NotificationType.QUOTE_OFFERED, quote.getTitle(),
                Map.of("quoteId", quoteId.toString()));
        return viewOf(quote);
    }

    /** La marque accepte l'offre : réservation directe créée (idempotent, clé obligatoire). */
    @Transactional
    public QuoteView accept(Actor actor, UUID quoteId, String idempotencyKey) {
        requireBrand(actor);
        return idempotency.execute(actor.userId(), "quote.accept", idempotencyKey, IdempotencyService.hashOf(quoteId),
                QuoteView.class, () -> {
                    Quote quote = lockedOfBrand(actor, quoteId);
                    if (quote.getStatus() != QuoteStatus.OFFERED) {
                        throw new ConflictException("QUOTE_NOT_OFFERED", "There is no offer to accept on this quote");
                    }
                    if (quote.offerExpiredAt(clock.instant())) {
                        throw new ConflictException("QUOTE_EXPIRED", "This offer has expired: ask the creator for a new one");
                    }
                    Creator creator = creators.findById(quote.getCreatorId()).orElseThrow();
                    Booking booking = directBookings.create(quote.getBrandId(), creator.getId(), creator.getPrimaryRole(),
                            quote.getPrice(), quote.getTitle(), quote.getDeliveryDays(), BookingSource.QUOTE, quote.getId(),
                            actor.userId());
                    machines.transition(quote, QuoteStatus.ACCEPTED);
                    quote.linkBooking(booking.getId());
                    quotes.flush();
                    notifications.notify(creator.getUserId(), NotificationType.QUOTE_ACCEPTED, quote.getTitle(),
                            Map.of("quoteId", quoteId.toString(), "bookingId", booking.getId().toString()));
                    return viewOf(quote);
                });
    }

    /**
     * Passe à {@code EXPIRED} les offres dont la validité est dépassée (lues déjà « expirées » par {@link #view}, mais
     * restées {@code OFFERED} en base) et prévient les deux parties. Une transaction par devis : un échec n'arrête pas
     * les autres. @return nombre de devis expirés.
     */
    public int expireOverdue() {
        Instant now = clock.instant();
        List<UUID> ids = tx.execute(s -> quotes.findOverdueOfferIds(now));
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                if (Boolean.TRUE.equals(tx.execute(s -> expireOne(id, now)))) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.error("Could not expire quote {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    private boolean expireOne(UUID quoteId, Instant now) {
        Quote quote = quotes.findByIdForUpdate(quoteId).orElse(null);
        // relu sous verrou : le créateur a pu rechiffrer, ou la marque accepter, depuis la lecture de la liste
        if (quote == null || !quote.offerExpiredAt(now)) {
            return false;
        }
        machines.transition(quote, QuoteStatus.EXPIRED);
        quotes.flush();
        Map<String, Object> data = Map.of("quoteId", quoteId.toString());
        notifications.notify(brands.userIdOfBrand(quote.getBrandId()), NotificationType.QUOTE_EXPIRED, quote.getTitle(), data);
        creators.findById(quote.getCreatorId())
                .ifPresent(c -> notifications.notify(c.getUserId(), NotificationType.QUOTE_EXPIRED, quote.getTitle(), data));
        return true;
    }

    /** Le créateur décline une demande ou une offre ; la marque décline l'offre reçue. */
    @Transactional
    public QuoteView decline(Actor actor, UUID quoteId) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand or the creator can do this");
        }
        Quote quote = actor.isBrand() ? lockedOfBrand(actor, quoteId) : lockedOfCreator(actor, quoteId);
        if (actor.isBrand() && quote.getStatus() != QuoteStatus.OFFERED) {
            throw new ConflictException("QUOTE_NOT_OFFERED", "There is no offer to decline: withdraw the request instead");
        }
        machines.transition(quote, QuoteStatus.DECLINED);
        quotes.flush();
        UUID other = actor.isBrand() ? creatorProfiles.userIdOfCreator(quote.getCreatorId()) : brands.userIdOfBrand(quote.getBrandId());
        notifications.notify(other, NotificationType.QUOTE_DECLINED, quote.getTitle(), Map.of("quoteId", quoteId.toString()));
        return viewOf(quote);
    }

    /** La marque retire sa demande (avant ou après une offre). */
    @Transactional
    public QuoteView withdraw(Actor actor, UUID quoteId) {
        requireBrand(actor);
        Quote quote = lockedOfBrand(actor, quoteId);
        machines.transition(quote, QuoteStatus.WITHDRAWN);
        quotes.flush();
        notifications.notify(creatorProfiles.userIdOfCreator(quote.getCreatorId()), NotificationType.QUOTE_DECLINED,
                quote.getTitle(), Map.of("quoteId", quoteId.toString()));
        return viewOf(quote);
    }

    @Transactional(readOnly = true)
    public PageResponse<QuoteView> list(Actor actor, QuoteStatus status, Pageable pageable) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand or the creator can list quotes");
        }
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Quote> page;
        if (actor.isBrand()) {
            UUID brandId = brands.brandIdOf(actor.userId());
            page = status == null ? quotes.findByBrandId(brandId, safe) : quotes.findByBrandIdAndStatus(brandId, status, safe);
        } else {
            UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
            page = status == null ? quotes.findByCreatorId(creatorId, safe) : quotes.findByCreatorIdAndStatus(creatorId, status, safe);
        }
        Map<UUID, MarketplaceCreatorView> byCreator = views.creatorSummaries(page.getContent().stream().map(Quote::getCreatorId).collect(Collectors.toSet()));
        Map<UUID, String> names = views.brandNames(page.getContent().stream().map(Quote::getBrandId).collect(Collectors.toSet()));
        return PageResponse.from(page, q -> view(q, byCreator.get(q.getCreatorId()), names.get(q.getBrandId())));
    }

    @Transactional(readOnly = true)
    public QuoteView get(Actor actor, UUID quoteId) {
        Quote quote = quotes.findById(quoteId).orElseThrow(() -> new ResourceNotFoundException("quote", quoteId));
        boolean allowed = actor.isBrand() ? quote.getBrandId().equals(brands.brandIdOf(actor.userId()))
                : actor.isCreator() && quote.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId()));
        if (!allowed) {
            throw new ResourceNotFoundException("quote", quoteId);
        }
        return viewOf(quote);
    }

    // ------------------------------------------------------------------ vues et contrôles

    private QuoteView viewOf(Quote q) {
        return view(q, views.summary(creators.findById(q.getCreatorId()).orElseThrow()), brandName(q.getBrandId()));
    }

    private QuoteView view(Quote q, MarketplaceCreatorView creator, String brandName) {
        QuoteStatus status = q.offerExpiredAt(clock.instant()) ? QuoteStatus.EXPIRED : q.getStatus();
        return new QuoteView(q.getId(), q.getBrandId(), brandName, creator, q.getTitle(), q.getDescription(),
                q.getBudgetHint(), status, q.getPrice(), q.getCurrency(), q.getDeliveryDays(), q.getOfferMessage(),
                q.getOfferExpiresAt(), q.getBookingId(), chat.conversationOfQuote(q.getId()), q.getCreatedAt());
    }

    private String brandName(UUID brandId) {
        return views.brandNames(Set.of(brandId)).get(brandId);
    }

    private Quote lockedOfBrand(Actor actor, UUID quoteId) {
        return quotes.findByIdForUpdate(quoteId).filter(q -> q.getBrandId().equals(brands.brandIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("quote", quoteId));
    }

    private Quote lockedOfCreator(Actor actor, UUID quoteId) {
        return quotes.findByIdForUpdate(quoteId).filter(q -> q.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("quote", quoteId));
    }

    private static void requireBrand(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand can do this");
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
