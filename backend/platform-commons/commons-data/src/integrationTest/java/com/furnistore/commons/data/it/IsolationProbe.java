package com.furnistore.commons.data.it;

import com.furnistore.commons.data.TenantScopedEntity;
import com.furnistore.commons.data.audit.AuditMasked;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "isolation_probe")
public class IsolationProbe extends TenantScopedEntity {

    private String name;

    @AuditMasked
    private String phone;

    protected IsolationProbe() {
    }

    public IsolationProbe(String name, String phone) {
        this.name = name;
        this.phone = phone;
    }

    public String getName() {
        return name;
    }

    public void rename(String newName) {
        this.name = newName;
    }

    public void changePhone(String newPhone) {
        this.phone = newPhone;
    }
}
