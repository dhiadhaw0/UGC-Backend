package com.yougc.service;

import com.yougc.dto.Commands.AvailabilityEntry;
import com.yougc.dto.Views.AvailabilityView;
import com.yougc.entity.CreatorAvailability;
import com.yougc.exception.ApiException;
import com.yougc.mapper.ProfileMapper;
import com.yougc.repository.AvailabilityRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Calendrier du créateur : créneaux AVAILABLE et périodes BLOCKED, remplacés en bloc. */
@Service
public class AvailabilityService {

    private final AvailabilityRepository availability;
    private final CreatorProfileService profiles;
    private final ProfileMapper mapper;

    public AvailabilityService(AvailabilityRepository availability, CreatorProfileService profiles, ProfileMapper mapper) {
        this.availability = availability;
        this.profiles = profiles;
        this.mapper = mapper;
    }

    @Transactional
    public List<AvailabilityView> replace(UUID userId, List<AvailabilityEntry> entries) {
        UUID creatorId = profiles.creatorIdOf(userId);
        for (AvailabilityEntry e : entries) {
            if (e.endDate().isBefore(e.startDate())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                        "endDate must not be before startDate (" + e.startDate() + " > " + e.endDate() + ")");
            }
        }
        availability.deleteAllByCreatorId(creatorId);
        List<CreatorAvailability> saved = availability.saveAll(entries.stream()
                .map(e -> new CreatorAvailability(creatorId, e.startDate(), e.endDate(), e.kind()))
                .toList());
        return mapper.toAvailabilityViews(saved.stream()
                .sorted((a, b) -> a.getStartDate().compareTo(b.getStartDate()))
                .toList());
    }
}
