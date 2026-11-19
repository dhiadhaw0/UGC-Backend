package com.yougc.exception;

import org.springframework.http.HttpStatus;

/**
 * Erreur d'API avec statut HTTP et code stable explicites (401 INVALID_CREDENTIALS, 423 ACCOUNT_LOCKED...).
 * Mappée en RFC 7807 par {@code GlobalExceptionHandler}.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
