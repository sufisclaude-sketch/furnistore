package com.furnistore.commons.security;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The permission catalog (CLAUDE.md security rule 4). Code checks permissions, never role names.
 * Permissions are stable API: never rename one; add new ones and migrate role definitions.
 */
public final class Permissions {

    // Tenant administration
    public static final String TENANT_READ = "tenant:read";
    public static final String TENANT_UPDATE = "tenant:update";
    public static final String BRANCH_MANAGE = "branch:manage";
    public static final String USER_READ = "user:read";
    public static final String USER_INVITE = "user:invite";
    public static final String USER_MANAGE = "user:manage";
    public static final String ROLE_MANAGE = "role:manage";
    public static final String AUDIT_READ = "audit:read";

    // Catalog
    public static final String PRODUCT_READ = "product:read";
    public static final String PRODUCT_WRITE = "product:write";
    public static final String PRICE_MANAGE = "price:manage";

    // Inventory and purchasing
    public static final String SUPPLIER_READ = "supplier:read";
    public static final String SUPPLIER_MANAGE = "supplier:manage";
    public static final String PO_READ = "po:read";
    public static final String PO_CREATE = "po:create";
    public static final String PO_APPROVE = "po:approve";
    public static final String GRN_CREATE = "grn:create";
    public static final String STOCK_READ = "stock:read";
    public static final String STOCK_ADJUST = "stock:adjust";
    public static final String ADJUSTMENT_APPROVE = "adjustment:approve";
    public static final String TRANSFER_CREATE = "transfer:create";
    public static final String TRANSFER_RECEIVE = "transfer:receive";
    public static final String COUNT_PERFORM = "count:perform";

    // Billing
    public static final String CUSTOMER_READ = "customer:read";
    public static final String CUSTOMER_MANAGE = "customer:manage";
    public static final String QUOTATION_CREATE = "quotation:create";
    public static final String INVOICE_READ = "invoice:read";
    public static final String INVOICE_CREATE = "invoice:create";
    public static final String INVOICE_VOID = "invoice:void";
    public static final String DISCOUNT_APPROVE = "discount:approve";
    public static final String PAYMENT_RECORD = "payment:record";
    public static final String CREDIT_NOTE_CREATE = "creditnote:create";
    public static final String FINANCE_READ = "finance:read";

    // Dashboard
    public static final String DASHBOARD_READ = "dashboard:read";

    // Platform (SaaS owner only; never part of a tenant role)
    public static final String PLATFORM_TENANT_MANAGE = "platform:tenant:manage";
    public static final String PLATFORM_PLAN_MANAGE = "platform:plan:manage";

    public static final Set<String> PLATFORM = Set.of(PLATFORM_TENANT_MANAGE, PLATFORM_PLAN_MANAGE);

    public static final Set<String> TENANT = Set.of(
            TENANT_READ, TENANT_UPDATE, BRANCH_MANAGE, USER_READ, USER_INVITE, USER_MANAGE, ROLE_MANAGE, AUDIT_READ,
            PRODUCT_READ, PRODUCT_WRITE, PRICE_MANAGE,
            SUPPLIER_READ, SUPPLIER_MANAGE, PO_READ, PO_CREATE, PO_APPROVE, GRN_CREATE, STOCK_READ, STOCK_ADJUST,
            ADJUSTMENT_APPROVE, TRANSFER_CREATE, TRANSFER_RECEIVE, COUNT_PERFORM,
            CUSTOMER_READ, CUSTOMER_MANAGE, QUOTATION_CREATE, INVOICE_READ, INVOICE_CREATE, INVOICE_VOID,
            DISCOUNT_APPROVE, PAYMENT_RECORD, CREDIT_NOTE_CREATE, FINANCE_READ,
            DASHBOARD_READ);

    public static final Set<String> ALL = Stream.concat(TENANT.stream(), PLATFORM.stream())
            .collect(Collectors.toUnmodifiableSet());

    /** Administrative permissions: granted only when the token proves a second factor (rule 2). */
    public static final Set<String> REQUIRES_MFA = Stream.concat(
                    Stream.of(TENANT_UPDATE, BRANCH_MANAGE, USER_INVITE, USER_MANAGE, ROLE_MANAGE),
                    PLATFORM.stream())
            .collect(Collectors.toUnmodifiableSet());

    private Permissions() {
    }

    public static boolean requiresMfa(String permission) {
        return REQUIRES_MFA.contains(permission);
    }

    public static boolean isKnown(String permission) {
        return ALL.contains(permission);
    }
}
