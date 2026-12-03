package com.furnistore.commons.data.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Entity changes are not written to the audit log automatically. Use for high-volume ledger rows
 * that are themselves append-only records (e.g. stock movements); record business actions with
 * {@link AuditTrail} instead.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AuditExcluded {
}
