package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/**
 * Une agence : un propriétaire (qui porte le profil réservable), un nom, une description et, au choix, un responsable
 * de compte parmi les membres actifs. Les parts de revenus vivent dans {@link AgencyMember}.
 */
@Entity
@Table(name = "agencies")
@SQLRestriction("deleted_at is null")
public class Agency extends BaseEntity {

    @Column(name = "owner_creator_id", nullable = false, updatable = false)
    private UUID ownerCreatorId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "account_manager_creator_id")
    private UUID accountManagerCreatorId;

    protected Agency() {
        // JPA
    }

    public Agency(UUID ownerCreatorId, String name, String description) {
        this.ownerCreatorId = ownerCreatorId;
        this.name = name;
        this.description = description;
    }

    public void edit(String name, String description, UUID accountManagerCreatorId) {
        this.name = name;
        this.description = description;
        this.accountManagerCreatorId = accountManagerCreatorId;
    }

    public void clearAccountManager() {
        this.accountManagerCreatorId = null;
    }

    public UUID getOwnerCreatorId() {
        return ownerCreatorId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public UUID getAccountManagerCreatorId() {
        return accountManagerCreatorId;
    }
}
