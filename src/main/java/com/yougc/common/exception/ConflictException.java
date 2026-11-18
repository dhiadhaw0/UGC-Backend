package com.yougc.common.exception;

/** Conflit d'état ou de ressource (réponse 409) : doublon, verrou optimiste, clé d'idempotence rejouée... */
public class ConflictException extends RuntimeException {

    private final String code;

    public ConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
