package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.AgencyDtos.AgencyCreateRequest;
import com.yougc.dto.AgencyDtos.AgencyInvitationView;
import com.yougc.dto.AgencyDtos.AgencyMemberView;
import com.yougc.dto.AgencyDtos.AgencyPayoutView;
import com.yougc.dto.AgencyDtos.AgencyPublicView;
import com.yougc.dto.AgencyDtos.AgencyShareRequest;
import com.yougc.dto.AgencyDtos.AgencySharesRequest;
import com.yougc.dto.AgencyDtos.AgencyUpdateRequest;
import com.yougc.dto.AgencyDtos.AgencyView;
import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Agency;
import com.yougc.entity.AgencyMember;
import com.yougc.enums.AgencyMemberStatus;
import com.yougc.enums.NotificationType;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.AgencyMemberRepository;
import com.yougc.repository.AgencyRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.SplitPayoutRepository;
import com.yougc.util.PageRequests;
import com.yougc.util.ShareAllocator;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Mode agence. Le propriétaire crée l'agence, invite des créateurs, fixe la part de chacun et peut désigner un
 * responsable de compte. L'agence se réserve par son propriétaire (profil réservable) ; à la libération d'une part,
 * chaque membre est payé seul sur son compte de paiement (voir {@link EscrowService}).
 *
 * <p>Invariant : la somme des parts des membres {@code ACTIVE} vaut toujours 10 000 points de base. Une entrée ou une sortie le
 * conserve (un nouveau membre démarre à 0 ; une part qui se libère revient au propriétaire). Les réservations déjà faites ne
 * bougent pas : leurs pourcentages sont figés (voir {@link AgencyShareService}).
 */
@Service
public class AgencyService {

    private static final Set<String> SORTABLE = Set.of("createdAt");
    private static final Set<AgencyMemberStatus> ACTIVE_ONLY = Set.of(AgencyMemberStatus.ACTIVE);
    private static final Set<AgencyMemberStatus> OPEN = Set.of(AgencyMemberStatus.INVITED, AgencyMemberStatus.ACTIVE);

    private final AgencyRepository agencies;
    private final AgencyMemberRepository members;
    private final CreatorRepository creators;
    private final CreatorProfileService creatorProfiles;
    private final MarketplaceViews views;
    private final PayoutAccountService payouts;
    private final NotificationService notifications;
    private final SplitPayoutRepository splitPayouts;
    private final Clock clock;

    public AgencyService(AgencyRepository agencies, AgencyMemberRepository members, CreatorRepository creators,
                         CreatorProfileService creatorProfiles, MarketplaceViews views, PayoutAccountService payouts,
                         NotificationService notifications, SplitPayoutRepository splitPayouts, Clock clock) {
        this.agencies = agencies;
        this.members = members;
        this.creators = creators;
        this.creatorProfiles = creatorProfiles;
        this.views = views;
        this.payouts = payouts;
        this.notifications = notifications;
        this.splitPayouts = splitPayouts;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ agence

    @Transactional
    public AgencyView create(Actor actor, AgencyCreateRequest request) {
        UUID creatorId = requireCreator(actor);
        if (members.findByCreatorIdAndStatus(creatorId, AgencyMemberStatus.ACTIVE).isPresent()) {
            throw new ConflictException("ALREADY_IN_AGENCY", "You already belong to an agency");
        }
        Agency agency = agencies.saveAndFlush(new Agency(creatorId, request.name().trim(), clean(request.description())));
        members.saveAndFlush(AgencyMember.owner(agency.getId(), creatorId, clock.instant()));
        return view(agency, creatorId);
    }

    @Transactional(readOnly = true)
    public AgencyView mine(Actor actor) {
        UUID creatorId = requireCreator(actor);
        return view(agencyOf(creatorId), creatorId);
    }

    @Transactional
    public AgencyView update(Actor actor, AgencyUpdateRequest request) {
        UUID creatorId = requireCreator(actor);
        Agency agency = ownedLocked(creatorId);
        UUID manager = request.accountManagerCreatorId();
        if (manager != null && members.findByAgencyIdAndCreatorIdAndStatusIn(agency.getId(), manager, ACTIVE_ONLY).isEmpty()) {
            throw new BusinessRuleException("ACCOUNT_MANAGER_NOT_MEMBER", "The account manager must be an active member of the agency");
        }
        agency.edit(request.name().trim(), clean(request.description()), manager);
        agencies.flush();
        return view(agency, creatorId);
    }

    /** Profil public : qui compose l'agence de ce créateur (propriétaire), sans les pourcentages. */
    @Transactional(readOnly = true)
    public AgencyPublicView publicViewOfOwner(UUID creatorId) {
        Agency agency = agencies.findByOwnerCreatorId(creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("agency of creator", creatorId));
        List<AgencyMember> active = members.findByAgencyIdAndStatusInOrderByCreatedAtAsc(agency.getId(), ACTIVE_ONLY);
        Map<UUID, MarketplaceCreatorView> byId = views.creatorSummaries(active.stream().map(AgencyMember::getCreatorId).toList());
        UUID managerId = agency.getAccountManagerCreatorId();
        return new AgencyPublicView(agency.getId(), agency.getName(), agency.getDescription(),
                byId.get(agency.getOwnerCreatorId()), managerId == null ? null : byId.get(managerId),
                active.stream().filter(m -> !m.getCreatorId().equals(agency.getOwnerCreatorId()))
                        .map(m -> byId.get(m.getCreatorId())).toList());
    }

    // ------------------------------------------------------------------ membres

    @Transactional
    public AgencyView invite(Actor actor, UUID invitedCreatorId) {
        UUID creatorId = requireCreator(actor);
        Agency agency = ownedLocked(creatorId);
        if (!creators.existsById(invitedCreatorId)) {
            throw new ResourceNotFoundException("creator", invitedCreatorId);
        }
        if (members.findByCreatorIdAndStatus(invitedCreatorId, AgencyMemberStatus.ACTIVE).isPresent()) {
            throw new ConflictException("ALREADY_IN_AGENCY", "This creator already belongs to an agency");
        }
        if (members.findByAgencyIdAndCreatorIdAndStatusIn(agency.getId(), invitedCreatorId, OPEN).isPresent()) {
            throw new ConflictException("ALREADY_INVITED", "This creator is already invited");
        }
        members.saveAndFlush(AgencyMember.invited(agency.getId(), invitedCreatorId));
        notifications.notify(creatorProfiles.userIdOfCreator(invitedCreatorId), NotificationType.AGENCY_INVITATION, agency.getName(),
                Map.of("agencyId", agency.getId().toString()));
        return view(agency, creatorId);
    }

    @Transactional(readOnly = true)
    public List<AgencyInvitationView> myInvitations(Actor actor) {
        UUID creatorId = requireCreator(actor);
        List<AgencyMember> invites = members.findByCreatorIdAndStatusOrderByCreatedAtDesc(creatorId, AgencyMemberStatus.INVITED);
        Map<UUID, Agency> byId = agencies.findAllById(invites.stream().map(AgencyMember::getAgencyId).toList()).stream()
                .collect(Collectors.toMap(Agency::getId, a -> a));
        Map<UUID, MarketplaceCreatorView> owners = views.creatorSummaries(
                byId.values().stream().map(Agency::getOwnerCreatorId).toList());
        List<AgencyInvitationView> out = new ArrayList<>();
        for (AgencyMember invite : invites) {
            Agency agency = byId.get(invite.getAgencyId());
            if (agency != null) {
                out.add(new AgencyInvitationView(invite.getId(), agency.getId(), agency.getName(),
                        owners.get(agency.getOwnerCreatorId()), invite.getCreatedAt()));
            }
        }
        return out;
    }

    @Transactional
    public AgencyView accept(Actor actor, UUID invitationId) {
        UUID creatorId = requireCreator(actor);
        AgencyMember invite = invitationOf(creatorId, invitationId);
        agencies.findByIdForUpdate(invite.getAgencyId()).orElseThrow(() -> new ResourceNotFoundException("invitation", invitationId));
        if (members.findByCreatorIdAndStatus(creatorId, AgencyMemberStatus.ACTIVE).isPresent()) {
            throw new ConflictException("ALREADY_IN_AGENCY", "You already belong to an agency");
        }
        invite.activate(clock.instant());
        members.flush();
        return view(agencies.findById(invite.getAgencyId()).orElseThrow(), creatorId);
    }

    @Transactional
    public void decline(Actor actor, UUID invitationId) {
        UUID creatorId = requireCreator(actor);
        invitationOf(creatorId, invitationId).leave(AgencyMemberStatus.DECLINED);
        members.flush();
    }

    /** Un membre quitte l'agence : sa part revient au propriétaire. Le propriétaire, lui, ne peut pas partir. */
    @Transactional
    public void leave(Actor actor) {
        UUID creatorId = requireCreator(actor);
        AgencyMember me = members.findByCreatorIdAndStatus(creatorId, AgencyMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("agency of creator", creatorId));
        Agency agency = agencies.findByIdForUpdate(me.getAgencyId()).orElseThrow();
        if (agency.getOwnerCreatorId().equals(creatorId)) {
            throw new BusinessRuleException("AGENCY_OWNER_CANNOT_LEAVE", "The owner cannot leave the agency");
        }
        removeMember(agency, me, AgencyMemberStatus.LEFT);
    }

    @Transactional
    public AgencyView remove(Actor actor, UUID memberCreatorId) {
        UUID creatorId = requireCreator(actor);
        Agency agency = ownedLocked(creatorId);
        if (memberCreatorId.equals(creatorId)) {
            throw new BusinessRuleException("AGENCY_OWNER_CANNOT_LEAVE", "The owner cannot be removed from the agency");
        }
        AgencyMember target = members.findByAgencyIdAndCreatorIdAndStatusIn(agency.getId(), memberCreatorId, OPEN)
                .orElseThrow(() -> new ResourceNotFoundException("agency member", memberCreatorId));
        if (target.isActive()) {
            removeMember(agency, target, AgencyMemberStatus.REMOVED);
        } else {
            target.leave(AgencyMemberStatus.REMOVED); // invitation retirée
            members.flush();
        }
        return view(agency, creatorId);
    }

    private void removeMember(Agency agency, AgencyMember member, AgencyMemberStatus newStatus) {
        int freed = member.getShareBps();
        member.leave(newStatus);
        if (member.getCreatorId().equals(agency.getAccountManagerCreatorId())) {
            agency.clearAccountManager();
        }
        AgencyMember owner = members.findByAgencyIdAndCreatorIdAndStatusIn(agency.getId(), agency.getOwnerCreatorId(), ACTIVE_ONLY)
                .orElseThrow();
        owner.setShareBps(owner.getShareBps() + freed);
        members.flush();
        agencies.flush();
    }

    // ------------------------------------------------------------------ parts de revenus

    /**
     * Remplace les parts : exactement les membres actifs, chacun entre 0 et 10 000, somme 10 000. Un membre qui doit être
     * payé (part > 0) doit avoir fini l'inscription à Stripe. N'agit que sur les réservations futures.
     */
    @Transactional
    public AgencyView setShares(Actor actor, AgencySharesRequest request) {
        UUID creatorId = requireCreator(actor);
        Agency agency = ownedLocked(creatorId);
        List<AgencyMember> active = members.findByAgencyIdAndStatusInOrderByCreatedAtAsc(agency.getId(), ACTIVE_ONLY);
        Map<UUID, Integer> wanted = new HashMap<>();
        for (AgencyShareRequest s : request.shares()) {
            if (wanted.put(s.creatorId(), s.shareBps()) != null) {
                throw new BusinessRuleException("AGENCY_SHARES_INVALID", "A member appears twice");
            }
        }
        Set<UUID> activeIds = active.stream().map(AgencyMember::getCreatorId).collect(Collectors.toCollection(HashSet::new));
        if (!wanted.keySet().equals(activeIds)) {
            throw new BusinessRuleException("AGENCY_SHARES_INVALID", "Shares must cover exactly the active members of the agency");
        }
        int total = wanted.values().stream().mapToInt(Integer::intValue).sum();
        if (total != ShareAllocator.FULL_BPS) {
            throw new BusinessRuleException("AGENCY_SHARES_INVALID", "Shares must add up to 100 % (got " + total + " of 10000 bps)");
        }
        for (Map.Entry<UUID, Integer> e : wanted.entrySet()) {
            if (e.getValue() > 0 && !e.getKey().equals(creatorId) && !payouts.isPayable(e.getKey())) {
                throw new BusinessRuleException("AGENCY_MEMBER_NOT_PAYABLE",
                        "A member with a share has not finished the payout onboarding");
            }
        }
        active.forEach(m -> m.setShareBps(wanted.get(m.getCreatorId())));
        members.flush();
        return view(agency, creatorId);
    }

    // ------------------------------------------------------------------ versements reçus

    @Transactional(readOnly = true)
    public PageResponse<AgencyPayoutView> myPayouts(Actor actor, Pageable pageable) {
        UUID creatorId = requireCreator(actor);
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        return PageResponse.from(splitPayouts.payoutsOf(creatorId, safe), p -> p);
    }

    // ------------------------------------------------------------------ utilitaires

    private UUID requireCreator(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a creator can use agencies");
        }
        return creatorProfiles.creatorIdOf(actor.userId());
    }

    private Agency agencyOf(UUID creatorId) {
        AgencyMember me = members.findByCreatorIdAndStatus(creatorId, AgencyMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("agency of creator", creatorId));
        return agencies.findById(me.getAgencyId()).orElseThrow(() -> new ResourceNotFoundException("agency", me.getAgencyId()));
    }

    private Agency ownedLocked(UUID creatorId) {
        Agency agency = agencies.findByOwnerCreatorId(creatorId).orElseThrow(() ->
                new ResourceNotFoundException("agency of creator", creatorId));
        return agencies.findByIdForUpdate(agency.getId()).orElseThrow();
    }

    private AgencyMember invitationOf(UUID creatorId, UUID invitationId) {
        AgencyMember invite = members.findById(invitationId)
                .filter(m -> m.getCreatorId().equals(creatorId) && m.getStatus() == AgencyMemberStatus.INVITED)
                .orElseThrow(() -> new ResourceNotFoundException("invitation", invitationId));
        return invite;
    }

    private AgencyView view(Agency agency, UUID viewerCreatorId) {
        List<AgencyMember> all = members.findByAgencyIdAndStatusInOrderByCreatedAtAsc(agency.getId(), OPEN);
        Map<UUID, MarketplaceCreatorView> byId = views.creatorSummaries(all.stream().map(AgencyMember::getCreatorId).toList());
        List<AgencyMemberView> out = all.stream()
                .map(m -> new AgencyMemberView(m.getId(), byId.get(m.getCreatorId()), m.getStatus(), m.getShareBps(),
                        m.getCreatorId().equals(agency.getOwnerCreatorId()),
                        m.getCreatorId().equals(agency.getAccountManagerCreatorId()), m.getJoinedAt()))
                .toList();
        int mine = all.stream().filter(m -> m.getCreatorId().equals(viewerCreatorId) && m.isActive())
                .mapToInt(AgencyMember::getShareBps).findFirst().orElse(0);
        return new AgencyView(agency.getId(), agency.getName(), agency.getDescription(), agency.getOwnerCreatorId(),
                agency.getAccountManagerCreatorId(), agency.getOwnerCreatorId().equals(viewerCreatorId), mine, out,
                agency.getCreatedAt());
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
