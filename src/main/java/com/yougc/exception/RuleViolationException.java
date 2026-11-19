package com.yougc.exception;

import java.util.List;

/**
 * Une ou plusieurs règles métier sont violées (réponse 422) : renvoie toute la liste des champs en cause
 * pour que l'app puisse les afficher d'un coup.
 */
public class RuleViolationException extends RuntimeException {

    public record Violation(String field, String code, String message) {
    }

    private final String code;
    private final List<Violation> violations;

    public RuleViolationException(String code, String message, List<Violation> violations) {
        super(message);
        this.code = code;
        this.violations = List.copyOf(violations);
    }

    public String getCode() {
        return code;
    }

    public List<Violation> getViolations() {
        return violations;
    }
}
