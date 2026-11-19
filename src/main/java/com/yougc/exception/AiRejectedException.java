package com.yougc.exception;

/**
 * Le service IA a refusé la requête (4xx : contrat violé, jeton invalide). Ce n'est pas une panne : on ne réessaie pas
 * et le circuit breaker ne la compte pas, mais l'appelant se replie quand même sur la formule Java.
 */
public class AiRejectedException extends RuntimeException {

    private final int status;

    public AiRejectedException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
