package com.yougc.service;

import com.yougc.entity.UgcShipping;
import com.yougc.enums.ShippingStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Seule classe autorisée à changer le statut d'un envoi :
 * <pre>
 * TO_SHIP → SHIPPED → DELIVERED (transporteur) → RECEIVED (confirmé par le créateur)
 * SHIPPED → RECEIVED ; SHIPPED ou DELIVERED → LOST ; LOST → SHIPPED (nouvel envoi)
 * </pre>
 */
@Component
public class ShippingStateMachine {

    private static final Map<ShippingStatus, Set<ShippingStatus>> ALLOWED = Map.of(
            ShippingStatus.TO_SHIP, Set.of(ShippingStatus.SHIPPED),
            ShippingStatus.SHIPPED, Set.of(ShippingStatus.DELIVERED, ShippingStatus.RECEIVED, ShippingStatus.LOST),
            ShippingStatus.DELIVERED, Set.of(ShippingStatus.RECEIVED, ShippingStatus.LOST),
            ShippingStatus.RECEIVED, Set.of(),
            ShippingStatus.LOST, Set.of(ShippingStatus.SHIPPED));

    public boolean canTransition(ShippingStatus from, ShippingStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public ShippingStatus transition(UgcShipping shipping, ShippingStatus to) {
        ShippingStatus from = shipping.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("UgcShipping", from, to);
        }
        shipping.applyStatus(to);
        return from;
    }
}
