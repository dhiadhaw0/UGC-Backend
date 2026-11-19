package com.yougc.dto;

import com.yougc.enums.AccountStatus;
import com.yougc.enums.UserType;

import java.time.Instant;
import java.util.UUID;

/** Vue d'un compte exposée aux autres modules et à l'API (jamais l'entité, jamais le hash du mot de passe). */
public record UserView(
        UUID id,
        String email,
        UserType userType,
        String firstName,
        String lastName,
        String phone,
        String avatarUrl,
        boolean emailVerified,
        AccountStatus status,
        Instant lastLoginAt,
        Instant createdAt) {
}
