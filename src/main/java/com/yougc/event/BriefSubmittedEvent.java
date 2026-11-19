package com.yougc.event;

import java.util.UUID;

/** Un brief vient d'être soumis : le matching génère les propositions (phase 3). */
public record BriefSubmittedEvent(UUID briefId, UUID brandId) {
}
