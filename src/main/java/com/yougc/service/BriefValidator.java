package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.entity.CampaignSizeSpec;
import com.yougc.entity.ProductionType;
import com.yougc.enums.CampaignSize;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.util.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Validation métier d'un brief.
 * <ul>
 *   <li>{@link #validateConsistency} : à chaque sauvegarde de brouillon (cohérence des réponses déjà données) ;</li>
 *   <li>{@link #validateForSubmission} : à la soumission (complétude, date non passée, budget compatible).</li>
 * </ul>
 */
@Component
public class BriefValidator {

    /** Pour la taille L, le budget n'a pas de plafond (« 10 000–25 000 € et plus »). */
    static final CampaignSize OPEN_ENDED_SIZE = CampaignSize.L;

    private final CatalogService catalog;
    private final BudgetService budget;

    public BriefValidator(CatalogService catalog, BudgetService budget) {
        this.catalog = catalog;
        this.budget = budget;
    }

    public List<Violation> validateConsistency(Brief b) {
        List<Violation> errors = new ArrayList<>();
        if (b.getTimelineStart() != null && b.getTimelineEnd() != null && b.getTimelineEnd().isBefore(b.getTimelineStart())) {
            errors.add(new Violation("timelineEnd", "DATES_INCONSISTENT", "timelineEnd must not be before timelineStart"));
        }
        Optional<ProductionType> type = typeOf(b, errors);
        type.ifPresent(t -> {
            if (b.getBookingMode() != null && !t.getBookingModes().contains(b.getBookingMode())) {
                errors.add(new Violation("bookingMode", "BOOKING_MODE_NOT_ALLOWED",
                        "Booking mode " + b.getBookingMode() + " is not allowed for '" + t.getName()
                                + "'. Allowed: " + t.getBookingModes().stream().sorted().toList()));
            }
            if (!t.isCampaign() && b.getCampaignSize() != null) {
                errors.add(new Violation("campaignSize", "CAMPAIGN_SIZE_NOT_APPLICABLE",
                        "campaignSize only applies to campaign production types"));
            }
        });
        return errors;
    }

    public List<Violation> validateForSubmission(Brief b, LocalDate today) {
        List<Violation> errors = new ArrayList<>(validateConsistency(b));
        require(errors, "productionTypeId", b.getProductionTypeId() != null);
        require(errors, "objective", b.getObjective() != null && !b.getObjective().isBlank());
        require(errors, "style", b.getStyle() != null && !b.getStyle().isBlank());
        require(errors, "location", b.getLocation() != null && !b.getLocation().isBlank());
        require(errors, "timelineStart", b.getTimelineStart() != null);
        require(errors, "timelineEnd", b.getTimelineEnd() != null);
        require(errors, "budgetTier", b.getBudgetTier() != null);
        require(errors, "budgetAmount", b.getBudgetAmount() != null);
        require(errors, "bookingMode", b.getBookingMode() != null);

        if (b.getTimelineStart() != null && b.getTimelineStart().isBefore(today)) {
            errors.add(new Violation("timelineStart", "DATE_IN_PAST", "timelineStart must not be in the past"));
        }
        if (b.getProductionTypeId() == null) {
            return errors;
        }
        Optional<ProductionType> type = catalog.findProductionTypeOptional(b.getProductionTypeId());
        if (type.isEmpty()) {
            return errors; // déjà signalé par validateConsistency
        }
        ProductionType t = type.get();
        if (t.isCampaign()) {
            require(errors, "campaignSize", b.getCampaignSize() != null);
            if (b.getCampaignSize() != null && b.getBudgetAmount() != null) {
                checkCampaignBudget(b, errors);
            }
        } else if (b.getBudgetAmount() != null && b.getBudgetTier() != null) {
            Money min = budget.minimumBudget(t.getDefaultRoles(), b.getBudgetTier());
            if (b.getBudgetAmount().compareTo(min.amount()) < 0) {
                errors.add(new Violation("budgetAmount", "BUDGET_TOO_LOW",
                        "The budget is too low for '" + t.getName() + "' at tier " + b.getBudgetTier()
                                + ": minimum " + min.amount() + " " + min.currency()));
            }
        }
        return errors;
    }

    private void checkCampaignBudget(Brief b, List<Violation> errors) {
        Optional<CampaignSizeSpec> spec = catalog.findCampaignSize(b.getCampaignSize());
        if (spec.isEmpty()) {
            return;
        }
        BigDecimal amount = b.getBudgetAmount();
        if (amount.compareTo(spec.get().getMinBudget()) < 0) {
            errors.add(new Violation("budgetAmount", "BUDGET_TOO_LOW", "A " + b.getCampaignSize()
                    + " campaign requires at least " + spec.get().getMinBudget() + " " + spec.get().getCurrency()));
        } else if (b.getCampaignSize() != OPEN_ENDED_SIZE && amount.compareTo(spec.get().getMaxBudget()) > 0) {
            errors.add(new Violation("budgetAmount", "BUDGET_TOO_HIGH", "A " + b.getCampaignSize()
                    + " campaign is limited to " + spec.get().getMaxBudget() + " " + spec.get().getCurrency()
                    + "; choose a larger size"));
        }
    }

    private Optional<ProductionType> typeOf(Brief b, List<Violation> errors) {
        if (b.getProductionTypeId() == null) {
            return Optional.empty();
        }
        Optional<ProductionType> type = catalog.findProductionTypeOptional(b.getProductionTypeId());
        if (type.isEmpty()) {
            errors.add(new Violation("productionTypeId", "UNKNOWN_PRODUCTION_TYPE", "Unknown production type"));
        } else if (!type.get().isActive()) {
            errors.add(new Violation("productionTypeId", "PRODUCTION_TYPE_INACTIVE", "This production type is not available"));
            return Optional.empty();
        }
        return type;
    }

    private static void require(List<Violation> errors, String field, boolean present) {
        if (!present) {
            errors.add(new Violation(field, "FIELD_REQUIRED", field + " is required to submit the brief"));
        }
    }
}
