package com.yougc.dto;

import com.yougc.enums.OnboardingStep;

import java.util.List;

/** Checklist d'accueil des nouveaux comptes. */
public final class OnboardingDtos {

    private OnboardingDtos() {
    }

    public record OnboardingStepView(OnboardingStep step, boolean done) {
    }

    /** {@code complete} = toutes les étapes faites ; les compteurs sont ceux du serveur. */
    public record OnboardingChecklist(List<OnboardingStepView> steps, int doneCount, int totalCount, boolean complete) {
    }
}
