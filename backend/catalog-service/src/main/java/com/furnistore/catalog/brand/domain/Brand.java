package com.furnistore.catalog.brand.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

/** A manufacturer or label, e.g. "Home Centre", "Godrej Interio". Deactivated, never deleted. */
@Entity
@Table(name = "brand")
public class Brand extends TenantScopedEntity {

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "name_en", nullable = false)
    private String nameEn;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Column(nullable = false)
    private boolean active;

    protected Brand() {
    }

    public Brand(String code, String nameEn, @Nullable String nameAr) {
        this.code = code;
        this.active = true;
        applyNames(nameEn, nameAr);
    }

    public void rename(String newNameEn, @Nullable String newNameAr) {
        applyNames(newNameEn, newNameAr);
    }

    private void applyNames(String newNameEn, @Nullable String newNameAr) {
        this.nameEn = newNameEn;
        this.nameAr = newNameAr;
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

    public String getNameEn() {
        return nameEn;
    }

    public @Nullable String getNameAr() {
        return nameAr;
    }

    public boolean isActive() {
        return active;
    }
}
