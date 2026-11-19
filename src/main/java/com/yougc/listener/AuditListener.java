package com.yougc.listener;

import com.yougc.event.CreatorVerificationDecidedEvent;
import com.yougc.service.AuditService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Les décisions de l'administration sont inscrites au journal d'audit dans la transaction qui les a prises. */
@Component
public class AuditListener {

    private final AuditService audit;

    public AuditListener(AuditService audit) {
        this.audit = audit;
    }

    @EventListener
    public void onCreatorVerificationDecided(CreatorVerificationDecidedEvent e) {
        audit.record(e.decidedBy(), "CREATOR_VERIFICATION_" + e.to().name(), "Creator", e.creatorId(),
                Map.of("status", e.from().name()),
                Map.of("status", e.to().name(), "reason", e.reason() == null ? "" : e.reason()));
    }
}
