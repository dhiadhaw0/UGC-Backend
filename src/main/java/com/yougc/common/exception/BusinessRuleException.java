package com.yougc.common.exception;

/** Règle métier violée (réponse 422). {@code code} est un identifiant stable exploitable par les apps. */
public class BusinessRuleException extends RuntimeException {

    private final String code;

    public BusinessRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
