package com.yougc.listener;

import com.yougc.event.BriefSubmittedEvent;
import com.yougc.service.MatchingService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Chaîne d'événements : BriefSubmitted → le matching génère les propositions.
 * Listener synchrone (même transaction que la soumission) : brief SUBMITTED → MATCHED de façon atomique.
 */
@Component
public class MatchingListener {

    private final MatchingService matching;

    public MatchingListener(MatchingService matching) {
        this.matching = matching;
    }

    @EventListener
    public void onBriefSubmitted(BriefSubmittedEvent event) {
        matching.generateForSubmittedBrief(event.briefId());
    }
}
