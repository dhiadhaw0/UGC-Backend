package com.yougc.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Page publique d'une marque : ce qu'un créateur doit savoir avant de travailler avec elle. */
public final class BrandPublicDtos {

    private BrandPublicDtos() {
    }

    /** Aucune donnée privée (cibles, budget par défaut) : seulement l'identité publique et les chiffres du serveur. */
    public record BrandPublicView(UUID id, String companyName, String industry, String website, String description,
                                  String logoUrl, String location, BigDecimal ratingAvg, int ratingCount,
                                  BrandStatsView stats) {
    }

    /** Chiffres calculés ; {@code avgPaymentHours} vaut null tant qu'aucune réservation n'a été payée. */
    public record BrandStatsView(int publishedJobs, int filledJobs, int completedBookings, int paidBookings,
                                 Integer avgPaymentHours) {
    }
}
