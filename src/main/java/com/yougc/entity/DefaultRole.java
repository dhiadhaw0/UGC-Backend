package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Rôle par défaut d'un type de production (table production_type_default_roles). */
@Embeddable
public record DefaultRole(
        @Enumerated(EnumType.STRING) @Column(name = "role", nullable = false) CreativeRole role,
        @Column(name = "is_required", nullable = false) boolean required,
        @Column(name = "quantity", nullable = false) int quantity) {
}
