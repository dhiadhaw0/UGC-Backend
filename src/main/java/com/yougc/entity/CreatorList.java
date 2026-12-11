package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

@Entity
@Table(name = "creator_lists")
@SQLRestriction("deleted_at is null")
public class CreatorList extends BaseEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "name", nullable = false)
    private String name;

    protected CreatorList() {
        // JPA
    }

    public CreatorList(UUID brandId, String name) {
        this.brandId = brandId;
        this.name = name;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public String getName() {
        return name;
    }

    public void rename(String name) {
        this.name = name;
    }

}
