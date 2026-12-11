package com.yougc.service;

import com.yougc.enums.CreatorBadge;
import com.yougc.enums.VerificationStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Règles d'attribution des badges. Pure et testée : aucun badge ne vient d'une saisie du créateur.
 * Seuils volontairement exigeants pour que « Top créateur » veuille dire quelque chose.
 */
public final class BadgePolicy {

    static final int TOP_MIN_REVIEWS = 5;
    static final BigDecimal TOP_MIN_RATING = new BigDecimal("4.50");
    static final int TOP_MIN_COMPLETED = 5;
    static final int FAST_MIN_RESPONSES = 3;
    static final int FAST_MAX_HOURS = 24;
    static final int RELIABLE_MIN_FINISHED = 5;
    static final int RELIABLE_MIN_SUCCESS_PERCENT = 95;

    private BadgePolicy() {
    }

    /** Données lues par le serveur ; {@code avgResponseHours} et {@code successPercent} valent null sans historique. */
    public record Inputs(VerificationStatus verification, BigDecimal ratingAvg, int ratingCount,
                         int completedBookings, int finishedBookings, Integer successPercent,
                         int respondedInvitations, Integer avgResponseHours) {
    }

    public static List<CreatorBadge> evaluate(Inputs in) {
        List<CreatorBadge> badges = new ArrayList<>();
        if (in.verification() == VerificationStatus.VERIFIED) {
            badges.add(CreatorBadge.VERIFIED);
        }
        if (in.ratingCount() >= TOP_MIN_REVIEWS && in.ratingAvg() != null
                && in.ratingAvg().compareTo(TOP_MIN_RATING) >= 0 && in.completedBookings() >= TOP_MIN_COMPLETED) {
            badges.add(CreatorBadge.TOP_CREATOR);
        }
        if (in.respondedInvitations() >= FAST_MIN_RESPONSES && in.avgResponseHours() != null
                && in.avgResponseHours() <= FAST_MAX_HOURS) {
            badges.add(CreatorBadge.FAST_RESPONDER);
        }
        if (in.finishedBookings() >= RELIABLE_MIN_FINISHED && in.successPercent() != null
                && in.successPercent() >= RELIABLE_MIN_SUCCESS_PERCENT) {
            badges.add(CreatorBadge.RELIABLE);
        }
        return List.copyOf(badges);
    }
}
