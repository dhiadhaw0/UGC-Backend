package com.yougc.service;

import com.yougc.mapper.ProfileMapper;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.entity.Creator;
import com.yougc.repository.AvailabilityRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.PortfolioItemRepository;
import com.yougc.dto.Commands.CreatorUpdate;
import com.yougc.dto.Views.CreatorView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Profil créateur : lecture (moi / par id selon visibilité) et mise à jour par le créateur lui-même. */
@Service
public class CreatorProfileService {

    private final CreatorRepository creators;
    private final PortfolioItemRepository portfolio;
    private final AvailabilityRepository availability;
    private final ProfileMapper mapper;

    public CreatorProfileService(CreatorRepository creators, PortfolioItemRepository portfolio,
                                 AvailabilityRepository availability, ProfileMapper mapper) {
        this.creators = creators;
        this.portfolio = portfolio;
        this.availability = availability;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public CreatorView getByUserId(UUID userId) {
        return toView(findByUserId(userId));
    }

    /**
     * Profil public : visible si le créateur est VERIFIED, ou si l'appelant est le propriétaire ou un admin.
     * Sinon 404 (on ne révèle pas l'existence d'un profil non validé).
     */
    @Transactional(readOnly = true)
    public CreatorView getVisible(UUID creatorId, UUID viewerUserId, boolean viewerIsAdmin) {
        Creator creator = creators.findById(creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
        boolean owner = creator.getUserId().equals(viewerUserId);
        if (creator.getVerificationStatus() != VerificationStatus.VERIFIED && !owner && !viewerIsAdmin) {
            throw new ResourceNotFoundException("creator", creatorId);
        }
        return toView(creator);
    }

    @Transactional
    public CreatorView update(UUID userId, CreatorUpdate cmd) {
        Creator creator = findByUserId(userId);

        if (cmd.rateMin() != null && cmd.rateMax() != null && cmd.rateMin().compareTo(cmd.rateMax()) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "rateMin must not exceed rateMax");
        }
        String username = cmd.username().trim();
        if (creators.existsByUsernameIgnoreCaseAndIdNot(username, creator.getId())) {
            throw new ConflictException("USERNAME_TAKEN", "This username is already taken");
        }
        Set<CreativeRole> secondary = cmd.secondaryRoles() == null || cmd.secondaryRoles().isEmpty()
                ? EnumSet.noneOf(CreativeRole.class)
                : EnumSet.copyOf(cmd.secondaryRoles());
        secondary.remove(cmd.primaryRole());

        creator.update(cmd.displayName().trim(), username, cmd.bio(), cmd.primaryRole(), secondary,
                cmd.location(), cmd.country() == null || cmd.country().isBlank() ? null : cmd.country().toUpperCase(Locale.ROOT),
                cmd.budgetTier(), scale(cmd.rateMin()), scale(cmd.rateMax()),
                cmd.currency() == null ? null : cmd.currency().toUpperCase(Locale.ROOT),
                cmd.available(), cmd.portfolioUrl(), cmd.experienceYears());
        creators.flush();
        return toView(creator);
    }

    /** Résout le créateur de l'utilisateur connecté (utilisé par portfolio et disponibilité). */
    @Transactional(readOnly = true)
    public UUID creatorIdOf(UUID userId) {
        return findByUserId(userId).getId();
    }

    /** Utilisateur propriétaire d'un profil créateur (notifications). */
    @Transactional(readOnly = true)
    public UUID userIdOfCreator(UUID creatorId) {
        return creators.findById(creatorId).map(Creator::getUserId)
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
    }

    private Creator findByUserId(UUID userId) {
        return creators.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("creator profile", userId));
    }

    private CreatorView toView(Creator creator) {
        return mapper.toView(creator,
                mapper.toPortfolioViews(portfolio.findByCreatorIdOrderByPositionAscCreatedAtAsc(creator.getId())),
                mapper.toAvailabilityViews(availability.findByCreatorIdOrderByStartDateAsc(creator.getId())));
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
