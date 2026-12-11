package com.yougc.event;

import java.util.UUID;

/** Un e-mail de réinitialisation de mot de passe doit être envoyé. */
public record PasswordResetRequestedEvent(UUID userId, String email, String firstName, String rawToken,
                                          String locale) {

    @Override
    public String toString() {
        return "PasswordResetRequestedEvent[userId=" + userId + "]"; // ne jamais journaliser le jeton
    }
}
