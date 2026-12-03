package com.furnistore.commons.data.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The field is recorded in the audit log as {@code "***"} (changed or not is still visible).
 * Use on PII such as customer phone and e-mail (CLAUDE.md "never log PII").
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface AuditMasked {
}
