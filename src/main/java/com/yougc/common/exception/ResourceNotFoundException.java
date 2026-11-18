package com.yougc.common.exception;

/** Ressource introuvable (ou masquée à l'appelant : on ne révèle pas l'existence d'une ressource d'autrui). */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }

    public ResourceNotFoundException(String resource, Object id) {
        super(resource + " not found: " + id);
    }
}
