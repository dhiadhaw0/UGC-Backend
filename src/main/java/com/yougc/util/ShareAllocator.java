package com.yougc.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Répartit un montant entre les membres d'une agence selon des points de base (10 000 = 100 %).
 *
 * <p>Chaque membre autre que le propriétaire reçoit son pourcentage arrondi au centime <b>inférieur</b> ; le propriétaire
 * reçoit tout le reste. La somme est donc exactement le montant réparti, sans centime perdu ni créé, et le reliquat
 * d'arrondi (au plus quelques centimes) va au propriétaire.
 */
public final class ShareAllocator {

    public static final int FULL_BPS = 10_000;

    private static final BigDecimal BPS = BigDecimal.valueOf(FULL_BPS);

    private ShareAllocator() {
    }

    public record Share(UUID creatorId, int bps) {
    }

    public record Allocation(UUID creatorId, BigDecimal gross) {
    }

    /**
     * @param amount  montant à répartir (décimales de la devise), positif
     * @param ownerId propriétaire de l'agence : reçoit le reliquat, même s'il n'a aucune part déclarée
     * @param shares  parts des membres (le propriétaire peut y figurer ou non) ; la somme ne dépasse pas 10 000
     * @return les montants strictement positifs, propriétaire d'abord puis les autres par identifiant
     */
    public static List<Allocation> allocate(BigDecimal amount, UUID ownerId, List<Share> shares) {
        return allocate(amount, ownerId, shares, 2);
    }

    /**
     * @param decimals décimales de la devise (2 pour l'euro, 3 pour le dinar) : les parts des autres membres sont
     *                 arrondies à la plus petite unité inférieure, le propriétaire reçoit le reliquat
     */
    public static List<Allocation> allocate(BigDecimal amount, UUID ownerId, List<Share> shares, int decimals) {
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > decimals) {
            throw new IllegalArgumentException("amount must be positive with at most " + decimals + " decimals: " + amount);
        }
        int total = shares.stream().mapToInt(Share::bps).sum();
        if (total > FULL_BPS || shares.stream().anyMatch(s -> s.bps() < 0)) {
            throw new IllegalArgumentException("shares must be non-negative and add up to at most 10000 bps (got " + total + ")");
        }
        BigDecimal othersTotal = BigDecimal.ZERO;
        List<Allocation> others = new ArrayList<>();
        for (Share share : shares.stream().filter(s -> !s.creatorId().equals(ownerId))
                .sorted(Comparator.comparing(Share::creatorId)).toList()) {
            BigDecimal gross = amount.multiply(BigDecimal.valueOf(share.bps())).divide(BPS, decimals, RoundingMode.DOWN);
            if (gross.signum() > 0) {
                others.add(new Allocation(share.creatorId(), gross));
                othersTotal = othersTotal.add(gross);
            }
        }
        List<Allocation> result = new ArrayList<>();
        BigDecimal ownerGross = amount.subtract(othersTotal);
        if (ownerGross.signum() > 0) {
            result.add(new Allocation(ownerId, ownerGross));
        }
        result.addAll(others);
        return result;
    }
}
