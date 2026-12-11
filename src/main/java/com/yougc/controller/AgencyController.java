package com.yougc.controller;

import com.yougc.dto.AgencyDtos.AgencyCreateRequest;
import com.yougc.dto.AgencyDtos.AgencyInviteRequest;
import com.yougc.dto.AgencyDtos.AgencyInvitationView;
import com.yougc.dto.AgencyDtos.AgencyPayoutView;
import com.yougc.dto.AgencyDtos.AgencyPublicView;
import com.yougc.dto.AgencyDtos.AgencySharesRequest;
import com.yougc.dto.AgencyDtos.AgencyUpdateRequest;
import com.yougc.dto.AgencyDtos.AgencyView;
import com.yougc.dto.PageResponse;
import com.yougc.security.CurrentUser;
import com.yougc.service.AgencyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Mode agence : profil d'agence, membres, parts de revenus, invitations et versements reçus. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "agencies")
public class AgencyController {

    private final AgencyService agencies;

    public AgencyController(AgencyService agencies) {
        this.agencies = agencies;
    }

    @PostMapping("/agencies")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée mon agence (je suis propriétaire, avec 100 % des revenus)")
    public AgencyView createAgency(@Valid @RequestBody AgencyCreateRequest request) {
        return agencies.create(CurrentUser.actor(), request);
    }

    @GetMapping("/agencies/me")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mon agence (propriétaire ou membre actif), parts comprises ; 404 si je n'en ai pas")
    public AgencyView myAgency() {
        return agencies.mine(CurrentUser.actor());
    }

    @PutMapping("/agencies/me")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Modifie le profil de mon agence et son responsable de compte (propriétaire)")
    public AgencyView updateMyAgency(@Valid @RequestBody AgencyUpdateRequest request) {
        return agencies.update(CurrentUser.actor(), request);
    }

    @PostMapping("/agencies/me/members")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Invite un créateur dans mon agence (propriétaire)")
    public AgencyView inviteAgencyMember(@Valid @RequestBody AgencyInviteRequest request) {
        return agencies.invite(CurrentUser.actor(), request.creatorId());
    }

    @DeleteMapping("/agencies/me/members/{creatorId}")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Retire un membre (ou annule son invitation) ; sa part revient au propriétaire")
    public AgencyView removeAgencyMember(@PathVariable UUID creatorId) {
        return agencies.remove(CurrentUser.actor(), creatorId);
    }

    @PutMapping("/agencies/me/shares")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Fixe la part de chaque membre actif (somme 100 %) ; n'agit que sur les réservations futures")
    public AgencyView setAgencyShares(@Valid @RequestBody AgencySharesRequest request) {
        return agencies.setShares(CurrentUser.actor(), request);
    }

    @PostMapping("/agencies/me/leave")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Quitte mon agence (impossible pour le propriétaire)")
    public void leaveAgency() {
        agencies.leave(CurrentUser.actor());
    }

    @GetMapping("/creators/me/agency-invitations")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mes invitations à rejoindre une agence")
    public List<AgencyInvitationView> agencyInvitations() {
        return agencies.myInvitations(CurrentUser.actor());
    }

    @PostMapping("/agency-invitations/{id}/accept")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Accepte une invitation : je rejoins l'agence avec une part de 0 % jusqu'à ce que le propriétaire la fixe")
    public AgencyView acceptAgencyInvitation(@PathVariable UUID id) {
        return agencies.accept(CurrentUser.actor(), id);
    }

    @PostMapping("/agency-invitations/{id}/decline")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Refuse une invitation")
    public void declineAgencyInvitation(@PathVariable UUID id) {
        agencies.decline(CurrentUser.actor(), id);
    }

    @GetMapping("/creators/{creatorId}/agency")
    @Operation(summary = "Profil public de l'agence dont ce créateur est propriétaire (sans pourcentages) ; 404 sinon")
    public AgencyPublicView creatorAgency(@PathVariable UUID creatorId) {
        return agencies.publicViewOfOwner(creatorId);
    }

    @GetMapping("/creators/me/agency-payouts")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Ce que j'ai reçu en tant que membre d'une agence, part libérée par part libérée")
    public PageResponse<AgencyPayoutView> myAgencyPayouts(@ParameterObject Pageable pageable) {
        return agencies.myPayouts(CurrentUser.actor(), pageable);
    }
}
