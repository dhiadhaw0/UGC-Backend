package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

@Entity
@Table(name = "creator_list_members")
@SQLRestriction("deleted_at is null")
public class CreatorListMember extends BaseEntity {

    @Column(name = "list_id", nullable = false, updatable = false)
    private UUID listId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    protected CreatorListMember() {
        // JPA
    }

    public CreatorListMember(UUID listId, UUID creatorId) {
        this.listId = listId;
        this.creatorId = creatorId;
    }

    public UUID getListId() {
        return listId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }


}
