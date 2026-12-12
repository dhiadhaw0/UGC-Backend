package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.OnboardingDtos.OnboardingChecklist;
import com.yougc.dto.OnboardingDtos.OnboardingStepView;
import com.yougc.enums.OnboardingStep;
import com.yougc.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Accueil guidé : une checklist en lecture seule, calculée à chaque appel à partir de l'état réel du compte.
 * Rien n'est stocké (pas de « fait » à désynchroniser) ; seules des lectures SQL.
 */
@Service
@Transactional(readOnly = true)
public class OnboardingService {

    private final JdbcClient jdbc;

    public OnboardingService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public OnboardingChecklist checklist(Actor actor) {
        List<OnboardingStepView> steps = new ArrayList<>();
        if (actor.isCreator()) {
            UUID creatorId = jdbc.sql("SELECT id FROM creators WHERE user_id = :u AND deleted_at IS NULL")
                    .param("u", actor.userId()).query(UUID.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CREATOR_PROFILE_NOT_FOUND", "Profil créateur introuvable"));
            steps.add(step(OnboardingStep.PROFILE, exists("""
                    SELECT 1 FROM creators WHERE id = :id AND coalesce(trim(bio), '') <> '' AND coalesce(trim(location), '') <> ''
                    """, creatorId)));
            steps.add(step(OnboardingStep.PORTFOLIO, exists("""
                    SELECT 1 FROM creator_portfolio_items WHERE creator_id = :id AND deleted_at IS NULL
                    """, creatorId)));
            steps.add(step(OnboardingStep.RATES, exists("""
                    SELECT 1 FROM creators WHERE id = :id AND rate_min IS NOT NULL AND rate_max IS NOT NULL
                    """, creatorId)));
            steps.add(step(OnboardingStep.PAYOUT, exists("""
                    SELECT 1 FROM creators c WHERE c.id = :id AND (c.payout_mode = 'WALLET' OR EXISTS (
                        SELECT 1 FROM creator_payout_accounts a
                        WHERE a.creator_id = c.id AND a.deleted_at IS NULL AND a.payouts_enabled))
                    """, creatorId)));
            steps.add(step(OnboardingStep.VERIFIED, exists("""
                    SELECT 1 FROM creators WHERE id = :id AND verification_status = 'VERIFIED'
                    """, creatorId)));
        } else if (actor.isBrand()) {
            UUID brandId = jdbc.sql("SELECT id FROM brands WHERE user_id = :u AND deleted_at IS NULL")
                    .param("u", actor.userId()).query(UUID.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BRAND_PROFILE_NOT_FOUND", "Profil de marque introuvable"));
            steps.add(step(OnboardingStep.PROFILE, exists("""
                    SELECT 1 FROM brands WHERE id = :id AND coalesce(trim(industry), '') <> '' AND coalesce(trim(description), '') <> ''
                    """, brandId)));
            steps.add(step(OnboardingStep.FIRST_PROJECT, exists("""
                    SELECT 1 WHERE EXISTS (SELECT 1 FROM briefs WHERE brand_id = :id AND deleted_at IS NULL)
                       OR EXISTS (SELECT 1 FROM job_posts WHERE brand_id = :id AND deleted_at IS NULL)
                       OR EXISTS (SELECT 1 FROM ugc_campaigns WHERE brand_id = :id AND deleted_at IS NULL)
                    """, brandId)));
            steps.add(step(OnboardingStep.FIRST_PAYMENT, exists("""
                    SELECT 1 FROM payments WHERE brand_id = :id AND paid_at IS NOT NULL
                    """, brandId)));
        } else {
            throw new ApiException(HttpStatus.FORBIDDEN, "ONBOARDING_NOT_APPLICABLE", "Pas de checklist pour ce compte");
        }
        int done = (int) steps.stream().filter(OnboardingStepView::done).count();
        return new OnboardingChecklist(List.copyOf(steps), done, steps.size(), done == steps.size());
    }

    private boolean exists(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query((rs, n) -> 1).optional().isPresent();
    }

    private static OnboardingStepView step(OnboardingStep step, boolean done) {
        return new OnboardingStepView(step, done);
    }
}
