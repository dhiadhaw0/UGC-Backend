package com.yougc.common.exception;

/**
 * Levée par une StateMachine quand une transition de statut n'est pas autorisée (spec section 6).
 */
public class IllegalStateTransitionException extends RuntimeException {

    private final String entity;
    private final String from;
    private final String to;

    public IllegalStateTransitionException(String entity, Object from, Object to) {
        super("Illegal state transition for " + entity + ": " + from + " -> " + to);
        this.entity = entity;
        this.from = String.valueOf(from);
        this.to = String.valueOf(to);
    }

    public String getEntity() {
        return entity;
    }

    public String getFrom() {
        return from;
    }

    public String getTo() {
        return to;
    }
}
