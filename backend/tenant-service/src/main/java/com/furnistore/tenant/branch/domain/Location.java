package com.furnistore.tenant.branch.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

/** A storage location inside a branch (showroom floor, stock room, bin, repair corner, in transit). */
@Entity
@Table(name = "location")
public class Location extends TenantScopedEntity {

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LocationType type;

    @Column(nullable = false)
    private boolean active;

    protected Location() {
    }

    public Location(UUID branchId, String code, String name, LocationType type) {
        this.branchId = branchId;
        this.code = code;
        this.name = name;
        this.type = type;
        this.active = true;
    }

    public void update(String newName, LocationType newType, boolean nowActive) {
        this.name = newName;
        this.type = newType;
        this.active = nowActive;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public LocationType getType() {
        return type;
    }

    public boolean isActive() {
        return active;
    }
}
