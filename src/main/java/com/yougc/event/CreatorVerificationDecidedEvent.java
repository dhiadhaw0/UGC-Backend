package com.yougc.event;

import com.yougc.enums.VerificationStatus;

import java.util.UUID;

/** Un administrateur a validé ou rejeté un créateur (consommé par les notifications et l'audit en phase 6). */
public record CreatorVerificationDecidedEvent(UUID creatorId, UUID userId, VerificationStatus from,
                                              VerificationStatus to, UUID decidedBy, String reason) {
}
