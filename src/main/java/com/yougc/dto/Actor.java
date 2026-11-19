package com.yougc.dto;

import com.yougc.enums.UserType;

import java.util.UUID;

/** Utilisateur qui agit (identifié par le JWT) : transmis aux services, qui n'accèdent jamais au contexte de sécurité. */
public record Actor(UUID userId, UserType type) {

    public boolean isAdmin() {
        return type == UserType.ADMIN;
    }

    public boolean isBrand() {
        return type == UserType.BRAND;
    }

    public boolean isCreator() {
        return type == UserType.CREATOR;
    }
}
