package com.yougc.exception;

/**
 * Le service IA ne répond pas correctement (réseau, délai dépassé, erreur 5xx, circuit ouvert, réponse incohérente).
 * Jamais renvoyée à l'utilisateur : l'appelant se replie sur la formule Java ou le modèle de texte.
 */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
