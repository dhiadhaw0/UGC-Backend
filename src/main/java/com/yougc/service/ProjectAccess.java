package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.entity.Booking;
import com.yougc.entity.BookingMember;
import com.yougc.entity.Creator;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.CreatorRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Droits communs aux parties d'un projet (tableau, fichiers, contrats, rendez-vous) : participants = la marque de la
 * réservation et ses créateurs ACCEPTED ; l'admin lit seulement ; un tiers reçoit 404 ; on n'écrit que tant que la
 * réservation n'est ni annulée, ni terminée, ni en litige.
 */
@Service
public class ProjectAccess {

    static final Set<BookingStatus> CLOSED = EnumSet.of(BookingStatus.CANCELLED, BookingStatus.COMPLETED, BookingStatus.DISPUTED);

    private final BookingService bookings;
    private final BookingMemberRepository members;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;

    public ProjectAccess(BookingService bookings, BookingMemberRepository members, CreatorRepository creators,
                         BrandProfileService brands, CreatorProfileService creatorProfiles) {
        this.bookings = bookings;
        this.members = members;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
    }

    /** Qui agit sur quelle réservation, une fois les droits vérifiés. */
    public record Ctx(Booking booking, Actor actor, UUID creatorId) {
        public boolean brand() {
            return actor.isBrand();
        }
    }

    /** Lecture : participant ou admin (404 pour un tiers). */
    public Booking reader(Actor actor, UUID bookingId) {
        return bookings.requireAccess(actor, bookingId);
    }

    public static boolean isOpen(Booking booking) {
        return !CLOSED.contains(booking.getStatus());
    }

    /** Écriture : marque propriétaire ou créateur ACCEPTED, réservation encore ouverte. */
    public Ctx writer(Actor actor, UUID bookingId) {
        Booking booking = reader(actor, bookingId);
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Admins can read a project but not change it");
        }
        UUID creatorId = null;
        if (actor.isCreator()) {
            UUID mine = creatorProfiles.creatorIdOf(actor.userId());
            creatorId = mine;
            if (acceptedMembers(bookingId).stream().noneMatch(m -> m.getCreatorId().equals(mine))) {
                throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only accepted team members can change the project");
            }
        }
        if (!isOpen(booking)) {
            throw new ConflictException("PROJECT_CLOSED", "This booking is closed: its project can no longer be changed");
        }
        return new Ctx(booking, actor, creatorId);
    }

    public List<BookingMember> acceptedMembers(UUID bookingId) {
        return members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.ACCEPTED).toList();
    }

    /** Utilisateurs participants : la marque et les créateurs acceptés. */
    @Transactional(readOnly = true)
    public Set<UUID> participantUserIds(Booking booking) {
        Set<UUID> users = new LinkedHashSet<>();
        users.add(brands.userIdOfBrand(booking.getBrandId()));
        acceptedMembers(booking.getId()).forEach(m -> users.add(creatorProfiles.userIdOfCreator(m.getCreatorId())));
        return users;
    }

    /** Nom affiché de chaque auteur (la marque, ou le créateur). */
    @Transactional(readOnly = true)
    public Map<UUID, String> authorNames(Booking booking, Collection<UUID> userIds) {
        UUID brandUser = brands.userIdOfBrand(booking.getBrandId());
        Map<UUID, String> names = creators.findByUserIdIn(userIds.stream().filter(u -> !u.equals(brandUser)).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Creator::getUserId, Creator::getDisplayName, (a, b) -> a));
        if (userIds.contains(brandUser)) {
            names.put(brandUser, brands.nameOfBrand(booking.getBrandId()));
        }
        return names;
    }

    /** « BRAND » pour la marque de la réservation, « CREATOR » pour les autres participants. */
    public String roleOf(Booking booking, UUID userId) {
        return userId.equals(brands.userIdOfBrand(booking.getBrandId())) ? "BRAND" : "CREATOR";
    }
}
