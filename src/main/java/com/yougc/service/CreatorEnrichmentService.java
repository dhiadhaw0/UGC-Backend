package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.CreatorEnrichmentDtos.CaseStudyRequest;
import com.yougc.dto.CreatorEnrichmentDtos.CaseStudyView;
import com.yougc.dto.CreatorEnrichmentDtos.CertificationRequest;
import com.yougc.dto.CreatorEnrichmentDtos.CertificationView;
import com.yougc.dto.CreatorEnrichmentDtos.CreatorEnrichmentView;
import com.yougc.dto.CreatorEnrichmentDtos.CreatorStatsView;
import com.yougc.dto.CreatorEnrichmentDtos.EnrichmentUpdate;
import com.yougc.entity.Creator;
import com.yougc.entity.CreatorCaseStudy;
import com.yougc.entity.CreatorCertification;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.CreatorBadge;
import com.yougc.enums.Sector;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CaseStudyRepository;
import com.yougc.repository.CertificationRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.CreatorStatsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Profil enrichi : ce que le créateur déclare (compétences, langues, secteurs, vidéo, certifications, études de cas)
 * et ce que le serveur calcule (taux de réussite, temps de réponse, badges). Les chiffres ne se saisissent jamais.
 */
@Service
public class CreatorEnrichmentService {

    static final int MAX_CERTIFICATIONS = 10;
    static final int MAX_CASE_STUDIES = 10;

    private final CreatorRepository creators;
    private final CertificationRepository certifications;
    private final CaseStudyRepository caseStudies;
    private final CreatorStatsRepository stats;
    private final Clock clock;

    public CreatorEnrichmentService(CreatorRepository creators, CertificationRepository certifications,
                                    CaseStudyRepository caseStudies, CreatorStatsRepository stats, Clock clock) {
        this.creators = creators;
        this.certifications = certifications;
        this.caseStudies = caseStudies;
        this.stats = stats;
        this.clock = clock;
    }

    /** Lisible si le profil l'est : créateur vérifié, ou son propriétaire, ou un admin (sinon 404). */
    @Transactional(readOnly = true)
    public CreatorEnrichmentView view(Actor actor, UUID creatorId) {
        Creator creator = creators.findById(creatorId)
                .filter(c -> c.getVerificationStatus() == VerificationStatus.VERIFIED
                        || actor.isAdmin() || c.getUserId().equals(actor.userId()))
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
        return toView(creator);
    }

    @Transactional
    public CreatorEnrichmentView update(UUID userId, EnrichmentUpdate cmd) {
        Creator creator = own(userId);
        Set<Sector> sectors = cmd.sectors() == null || cmd.sectors().isEmpty()
                ? EnumSet.noneOf(Sector.class) : EnumSet.copyOf(cmd.sectors());
        String video = cmd.introVideoUrl() == null || cmd.introVideoUrl().isBlank() ? null : cmd.introVideoUrl().trim();
        creator.updateEnrichment(distinctSkills(cmd.skills()), distinctLanguages(cmd.languages()), sectors,
                video, cmd.turnaroundDays());
        creators.flush();
        return toView(creator);
    }

    @Transactional
    public CertificationView addCertification(UUID userId, CertificationRequest cmd) {
        Creator creator = own(userId);
        if (certifications.countByCreatorId(creator.getId()) >= MAX_CERTIFICATIONS) {
            throw new BusinessRuleException("CERTIFICATION_LIMIT_REACHED",
                    "At most " + MAX_CERTIFICATIONS + " certifications can be listed");
        }
        return view(certifications.save(new CreatorCertification(creator.getId(), cmd.name().trim(),
                blankToNull(cmd.issuer()), cmd.year(), blankToNull(cmd.credentialUrl()))));
    }

    @Transactional
    public void deleteCertification(UUID userId, UUID id) {
        Creator creator = own(userId);
        CreatorCertification c = certifications.findByIdAndCreatorId(id, creator.getId())
                .orElseThrow(() -> new ResourceNotFoundException("certification", id));
        c.markDeleted(clock.instant());
    }

    @Transactional
    public CaseStudyView addCaseStudy(UUID userId, CaseStudyRequest cmd) {
        Creator creator = own(userId);
        long count = caseStudies.countByCreatorId(creator.getId());
        if (count >= MAX_CASE_STUDIES) {
            throw new BusinessRuleException("CASE_STUDY_LIMIT_REACHED",
                    "At most " + MAX_CASE_STUDIES + " case studies can be listed");
        }
        CreatorCaseStudy study = new CreatorCaseStudy(creator.getId(), (int) count);
        apply(study, cmd);
        return view(caseStudies.save(study));
    }

    @Transactional
    public CaseStudyView updateCaseStudy(UUID userId, UUID id, CaseStudyRequest cmd) {
        Creator creator = own(userId);
        CreatorCaseStudy study = caseStudies.findByIdAndCreatorId(id, creator.getId())
                .orElseThrow(() -> new ResourceNotFoundException("case study", id));
        apply(study, cmd);
        caseStudies.flush();
        return view(study);
    }

    @Transactional
    public void deleteCaseStudy(UUID userId, UUID id) {
        Creator creator = own(userId);
        CreatorCaseStudy study = caseStudies.findByIdAndCreatorId(id, creator.getId())
                .orElseThrow(() -> new ResourceNotFoundException("case study", id));
        study.markDeleted(clock.instant());
    }

    /** Badges d'un créateur d'après ses réservations et ses avis (source unique : page du profil et filtre). */
    public List<CreatorBadge> badgesOf(Creator creator) {
        return badgesOf(creator, statsOf(creator.getId()));
    }

    private static List<CreatorBadge> badgesOf(Creator creator, CreatorStatsView figures) {
        return BadgePolicy.evaluate(new BadgePolicy.Inputs(
                creator.getVerificationStatus(), creator.getRatingAvg(), creator.getRatingCount(),
                figures.completedBookings(), figures.finishedBookings(), figures.successPercent(),
                figures.respondedInvitations(), figures.avgResponseHours()));
    }

    private CreatorEnrichmentView toView(Creator creator) {
        CreatorStatsView figures = statsOf(creator.getId());
        List<CreatorBadge> badges = badgesOf(creator, figures);
        return new CreatorEnrichmentView(List.copyOf(creator.getSkills()), List.copyOf(creator.getLanguages()),
                Set.copyOf(creator.getSectors()), creator.getIntroVideoUrl(), creator.getTurnaroundDays(),
                certifications.findByCreatorIdOrderByYearDescCreatedAtAsc(creator.getId()).stream()
                        .map(CreatorEnrichmentService::view).toList(),
                caseStudies.findByCreatorIdOrderByPositionAscCreatedAtAsc(creator.getId()).stream()
                        .map(CreatorEnrichmentService::view).toList(),
                figures, badges);
    }

    /** Taux de réussite = terminées / (terminées + litigieuses) ; délai de réponse moyen arrondi en heures. */
    CreatorStatsView statsOf(UUID creatorId) {
        int completed = (int) stats.countEngagements(creatorId, BookingStatus.COMPLETED);
        int disputed = (int) stats.countEngagements(creatorId, BookingStatus.DISPUTED);
        int finished = completed + disputed;
        Integer success = finished == 0 ? null : (int) Math.round(100.0 * completed / finished);
        int responded = (int) stats.countResponded(creatorId);
        Double seconds = stats.averageResponseSeconds(creatorId);
        Integer hours = seconds == null || responded == 0 ? null : (int) Math.round(seconds / 3600.0);
        return new CreatorStatsView(completed, finished, success, responded, hours);
    }

    private Creator own(UUID userId) {
        return creators.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("creator profile", userId));
    }

    private static void apply(CreatorCaseStudy study, CaseStudyRequest cmd) {
        study.update(cmd.title().trim(), blankToNull(cmd.clientName()), blankToNull(cmd.challenge()),
                blankToNull(cmd.solution()), blankToNull(cmd.result()), blankToNull(cmd.linkUrl()));
    }

    private static CertificationView view(CreatorCertification c) {
        return new CertificationView(c.getId(), c.getName(), c.getIssuer(), c.getYear(), c.getCredentialUrl());
    }

    private static CaseStudyView view(CreatorCaseStudy c) {
        return new CaseStudyView(c.getId(), c.getTitle(), c.getClientName(), c.getChallenge(), c.getSolution(),
                c.getResult(), c.getLinkUrl(), c.getPosition(), c.getCreatedAt());
    }

    /** Compétences sans doublon (casse ignorée), la première graphie est conservée. */
    static Set<String> distinctSkills(List<String> raw) {
        Map<String, String> byKey = new LinkedHashMap<>();
        if (raw != null) {
            for (String skill : raw) {
                String trimmed = skill == null ? "" : skill.trim();
                if (!trimmed.isEmpty()) {
                    byKey.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
                }
            }
        }
        return new TreeSet<>(byKey.values());
    }

    static Set<String> distinctLanguages(List<String> raw) {
        return raw == null ? new TreeSet<>() : new TreeSet<>(new ArrayList<>(raw));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
