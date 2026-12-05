package com.furnistore.tenant.branch.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

/** A store or warehouse of the tenant. Deactivated, never deleted (stock and invoices refer to it). */
@Entity
@Table(name = "branch")
public class Branch extends TenantScopedEntity {

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BranchType type;

    @Column(nullable = false)
    private String timezone;

    @Column(name = "address_line1")
    private @Nullable String addressLine1;

    @Column(name = "address_line2")
    private @Nullable String addressLine2;

    @Column
    private @Nullable String city;

    @Column(name = "state_code")
    private @Nullable String stateCode;

    @Column(name = "postal_code")
    private @Nullable String postalCode;

    @Column(nullable = false)
    private boolean active;

    protected Branch() {
    }

    public Branch(String code, String name, @Nullable String nameAr, BranchType type, String timezone, Address address) {
        this.code = code;
        this.active = true;
        apply(name, nameAr, type, timezone, address);
    }

    public void update(String newName, @Nullable String newNameAr, BranchType newType, String newTimezone, Address address) {
        apply(newName, newNameAr, newType, newTimezone, address);
    }

    private void apply(String newName, @Nullable String newNameAr, BranchType newType, String newTimezone, Address address) {
        this.name = newName;
        this.nameAr = newNameAr;
        this.type = newType;
        this.timezone = newTimezone;
        this.addressLine1 = address.line1();
        this.addressLine2 = address.line2();
        this.city = address.city();
        this.stateCode = address.stateCode();
        this.postalCode = address.postalCode();
    }

    public void deactivate() {
        this.active = false;
    }

    public void reactivate() {
        this.active = true;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public @Nullable String getNameAr() {
        return nameAr;
    }

    public BranchType getType() {
        return type;
    }

    public String getTimezone() {
        return timezone;
    }

    public Address getAddress() {
        return new Address(addressLine1, addressLine2, city, stateCode, postalCode);
    }

    public boolean isActive() {
        return active;
    }
}
