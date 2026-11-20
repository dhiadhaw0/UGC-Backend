package com.yougc.event;

/** Événements des appareils de notification. */
public final class DeviceEvents {

    private DeviceEvents() {
    }

    /** Le fournisseur de push a déclaré ce jeton invalide ou désinscrit : l'appareil doit être oublié. */
    public record DeviceTokenRejectedEvent(String token) {
    }
}
