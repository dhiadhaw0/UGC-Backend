package com.yougc.event;

import java.util.UUID;

/** Un e-mail de vérification doit être envoyé (le jeton en clair ne quitte jamais la mémoire ni cet e-mail). */
public record EmailVerificationRequestedEvent(UUID userId, String email, String firstName, String rawToken,
                                              String locale) {

    @Override
    public String toString() {
        return "EmailVerificationRequestedEvent[userId=" + userId + "]"; // ne jamais journaliser le jeton
    }
}
