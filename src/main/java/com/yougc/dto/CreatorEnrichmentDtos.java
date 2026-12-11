package com.yougc.dto;

import com.yougc.enums.CreatorBadge;
import com.yougc.enums.Sector;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Profil enrichi d'un créateur : compétences, langues, certifications, études de cas, chiffres et badges. */
public final class CreatorEnrichmentDtos {

    private CreatorEnrichmentDtos() {
    }

    /** Lecture : tout ce qui concerne la confiance, y compris les chiffres et badges calculés par le serveur. */
    public record CreatorEnrichmentView(List<String> skills, List<String> languages, Set<Sector> sectors,
                                        String introVideoUrl, Integer turnaroundDays,
                                        List<CertificationView> certifications, List<CaseStudyView> caseStudies,
                                        CreatorStatsView stats, List<CreatorBadge> badges) {
    }

    /** Chiffres lus dans les réservations ; {@code null} tant qu'il n'y a pas d'historique. */
    public record CreatorStatsView(int completedBookings, int finishedBookings, Integer successPercent,
                                   int respondedInvitations, Integer avgResponseHours) {
    }

    public record CertificationView(UUID id, String name, String issuer, Integer year, String credentialUrl) {
    }

    public record CaseStudyView(UUID id, String title, String clientName, String challenge, String solution,
                                String result, String linkUrl, int position, Instant createdAt) {
    }

    /** PUT /creators/me/enrichment : remplace compétences, langues, secteurs, vidéo et délai habituel. */
    public record EnrichmentUpdate(
            @Size(max = 20) List<@NotBlank @Size(max = 40) String> skills,
            @Size(max = 10) List<@Pattern(regexp = "^[a-z]{2}$", message = "must be a 2-letter lowercase ISO 639-1 code") String> languages,
            @Size(max = 8) Set<Sector> sectors,
            @Size(max = 500) @Pattern(regexp = Commands.HTTP_URL, message = "must be an http(s) URL") String introVideoUrl,
            @Min(1) @Max(365) Integer turnaroundDays) {
    }

    /** POST /creators/me/certifications */
    public record CertificationRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 120) String issuer,
            @Min(1970) @Max(2100) Integer year,
            @Size(max = 500) @Pattern(regexp = Commands.HTTP_URL, message = "must be an http(s) URL") String credentialUrl) {
    }

    /** POST / PUT /creators/me/case-studies */
    public record CaseStudyRequest(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 120) String clientName,
            @Size(max = 1000) String challenge,
            @Size(max = 1000) String solution,
            @Size(max = 1000) String result,
            @Size(max = 500) @Pattern(regexp = Commands.HTTP_URL, message = "must be an http(s) URL") String linkUrl) {
    }
}
