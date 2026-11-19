package com.yougc.event;

import java.util.UUID;

/** La marque a choisi une proposition : le booking est créé à partir d'elle (phase 4). */
public record ProposalSelectedEvent(UUID briefId, UUID proposalId, Kind kind) {

    public enum Kind {
        TEAM, CAMPAIGN
    }
}
