package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Rôle prévu pour une taille de campagne (table campaign_size_roles). */
@Embeddable
public record SizeRole(
        @Enumerated(EnumType.STRING) @Column(name = "role", nullable = false) CreativeRole role,
        @Column(name = "quantity", nullable = false) int quantity) {
}
