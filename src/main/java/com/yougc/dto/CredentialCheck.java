package com.yougc.dto;

/** Résultat d'une vérification d'identifiants (les compteurs d'échecs sont déjà persistés). */
public record CredentialCheck(Result result, UserView user) {

    public enum Result {
        OK,
        BAD_CREDENTIALS,
        /** Compte verrouillé (trop d'échecs). */
        LOCKED,
        EMAIL_NOT_VERIFIED,
        /** Compte suspendu ou supprimé. */
        INACTIVE
    }

    public boolean ok() {
        return result == Result.OK;
    }
}
