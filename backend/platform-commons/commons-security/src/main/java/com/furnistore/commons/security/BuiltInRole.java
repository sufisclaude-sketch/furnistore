package com.furnistore.commons.security;

import java.util.HashSet;
import java.util.Set;

import static com.furnistore.commons.security.Permissions.*;

/**
 * Roles every tenant starts with. tenant-service copies them into the tenant's role tables at
 * onboarding; admins can then add custom roles. Branch-scoped roles are assigned per branch.
 * {@code SALES_EXECUTIVE} is reserved for Phase 2.
 */
public enum BuiltInRole {

    TENANT_ADMIN("Tenant administrator", false, Permissions.TENANT),

    STORE_MANAGER("Store manager", true, Set.of(
            TENANT_READ, USER_READ, AUDIT_READ,
            PRODUCT_READ, PRODUCT_WRITE, PRICE_MANAGE,
            SUPPLIER_READ, SUPPLIER_MANAGE, PO_READ, PO_CREATE, PO_APPROVE, GRN_CREATE,
            STOCK_READ, STOCK_ADJUST, ADJUSTMENT_APPROVE, TRANSFER_CREATE, TRANSFER_RECEIVE, COUNT_PERFORM,
            CUSTOMER_READ, CUSTOMER_MANAGE, QUOTATION_CREATE, INVOICE_READ, INVOICE_CREATE, INVOICE_VOID,
            DISCOUNT_APPROVE, PAYMENT_RECORD, CREDIT_NOTE_CREATE, FINANCE_READ, DASHBOARD_READ)),

    INVENTORY_CLERK("Inventory clerk", true, Set.of(
            PRODUCT_READ, SUPPLIER_READ, PO_READ, GRN_CREATE,
            STOCK_READ, STOCK_ADJUST, TRANSFER_CREATE, TRANSFER_RECEIVE, COUNT_PERFORM)),

    PURCHASE_OFFICER("Purchase officer", true, Set.of(
            PRODUCT_READ, SUPPLIER_READ, SUPPLIER_MANAGE, PO_READ, PO_CREATE, GRN_CREATE, STOCK_READ)),

    CASHIER("Cashier / billing", true, Set.of(
            PRODUCT_READ, STOCK_READ, CUSTOMER_READ, CUSTOMER_MANAGE, QUOTATION_CREATE,
            INVOICE_READ, INVOICE_CREATE, PAYMENT_RECORD)),

    ACCOUNTANT("Accountant", false, Set.of(
            SUPPLIER_READ, PO_READ, INVOICE_READ, CUSTOMER_READ, FINANCE_READ, DASHBOARD_READ, AUDIT_READ)),

    VIEWER("Viewer", true, Set.of(
            PRODUCT_READ, STOCK_READ, PO_READ, INVOICE_READ, DASHBOARD_READ));

    private final String displayName;
    private final boolean branchScoped;
    private final Set<String> permissions;

    BuiltInRole(String displayName, boolean branchScoped, Set<String> permissions) {
        this.displayName = displayName;
        this.branchScoped = branchScoped;
        this.permissions = Set.copyOf(new HashSet<>(permissions));
    }

    public String displayName() {
        return displayName;
    }

    /** Assigned per branch (store-level jobs) rather than tenant-wide. */
    public boolean branchScoped() {
        return branchScoped;
    }

    public Set<String> permissions() {
        return permissions;
    }
}
