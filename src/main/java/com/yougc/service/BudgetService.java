package com.yougc.service;

import com.yougc.entity.DefaultRole;
import com.yougc.entity.RateRange;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.exception.BusinessRuleException;
import com.yougc.repository.RateRangeRepository;
import com.yougc.util.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Paliers et tarifs (M04) : estimation du coût d'une équipe et vérification des tarifs par palier. */
@Service
public class BudgetService {

    /** Une ligne d'équipe : un rôle, un nombre de personnes, un tarif unitaire. */
    public record TeamLine(CreativeRole role, int quantity, BigDecimal rate) {
        public TeamLine {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive");
            }
            if (rate == null || rate.signum() < 0) {
                throw new IllegalArgumentException("rate must be zero or positive");
            }
        }
    }

    private final RateRangeRepository rateRanges;

    public BudgetService(RateRangeRepository rateRanges) {
        this.rateRanges = rateRanges;
    }

    /** Coût total d'une équipe : somme des tarifs × quantités (en EUR, 2 décimales). */
    public Money estimateTeamCost(Collection<TeamLine> lines) {
        Money total = Money.zero(Money.DEFAULT_CURRENCY);
        for (TeamLine line : lines) {
            total = total.plus(Money.eur(line.rate().multiply(BigDecimal.valueOf(line.quantity()))));
        }
        return total;
    }

    @Transactional(readOnly = true)
    public Optional<RateRange> rangeFor(CreativeRole role, BudgetTier tier) {
        return rateRanges.findByRoleAndBudgetTier(role, tier);
    }

    /** Le tarif est-il dans la fourchette du rôle pour ce palier ? (faux si aucune fourchette n'existe) */
    @Transactional(readOnly = true)
    public boolean isRateWithinRange(CreativeRole role, BudgetTier tier, BigDecimal rate) {
        return rangeFor(role, tier).map(r -> r.contains(rate)).orElse(false);
    }

    /** Vérifie qu'un tarif créateur reste dans la fourchette de son palier (422 sinon). */
    @Transactional(readOnly = true)
    public void assertRateWithinRange(CreativeRole role, BudgetTier tier, BigDecimal rate) {
        RateRange range = rangeFor(role, tier).orElseThrow(() ->
                new BusinessRuleException("RATE_RANGE_UNDEFINED", "No rate range defined for " + role + " / " + tier));
        if (!range.contains(rate)) {
            throw new BusinessRuleException("RATE_OUT_OF_RANGE", "A " + role + " rate in tier " + tier
                    + " must be between " + range.getMinRate() + " and " + range.getMaxRate() + " (got " + rate + ")");
        }
    }

    /**
     * Budget minimum pour réaliser une production au palier donné : somme des tarifs minimums des rôles
     * obligatoires × leur quantité.
     */
    @Transactional(readOnly = true)
    public Money minimumBudget(Collection<DefaultRole> roles, BudgetTier tier) {
        List<TeamLine> lines = roles.stream()
                .filter(DefaultRole::required)
                .map(r -> new TeamLine(r.role(), r.quantity(), minRate(r.role(), tier)))
                .toList();
        return estimateTeamCost(lines);
    }

    /** Budget maximum « raisonnable » : somme des tarifs maximums des mêmes rôles obligatoires. */
    @Transactional(readOnly = true)
    public Money maximumBudget(Collection<DefaultRole> roles, BudgetTier tier) {
        List<TeamLine> lines = roles.stream()
                .filter(DefaultRole::required)
                .map(r -> new TeamLine(r.role(), r.quantity(), rangeFor(r.role(), tier)
                        .map(RateRange::getMaxRate).orElse(BigDecimal.ZERO)))
                .toList();
        return estimateTeamCost(lines);
    }

    /** Un rôle et le nombre de personnes (équipe type d'une taille de campagne par exemple). */
    public record RoleQuantity(CreativeRole role, int quantity) {
    }

    /** Coût d'une équipe type au plus bas des tarifs du palier. */
    @Transactional(readOnly = true)
    public Money minimumCost(Collection<RoleQuantity> roles, BudgetTier tier) {
        return cost(roles, r -> rangeFor(r.role(), tier).map(RateRange::getMinRate).orElse(BigDecimal.ZERO));
    }

    /** Coût d'une équipe type au milieu des fourchettes du palier. */
    @Transactional(readOnly = true)
    public Money midpointCost(Collection<RoleQuantity> roles, BudgetTier tier) {
        return cost(roles, r -> rangeFor(r.role(), tier)
                .map(x -> x.getMinRate().add(x.getMaxRate()).divide(BigDecimal.valueOf(2), 2, java.math.RoundingMode.HALF_UP))
                .orElse(BigDecimal.ZERO));
    }

    private Money cost(Collection<RoleQuantity> roles, java.util.function.Function<RoleQuantity, BigDecimal> rate) {
        return estimateTeamCost(roles.stream().map(r -> new TeamLine(r.role(), r.quantity(), rate.apply(r))).toList());
    }

    private BigDecimal minRate(CreativeRole role, BudgetTier tier) {
        return rangeFor(role, tier).map(RateRange::getMinRate).orElse(BigDecimal.ZERO);
    }
}
