package com.furnistore.commons.web.openapi;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Puts a controller (or a single handler method) into a Swagger group. Unannotated endpoints are
 * {@link Audience#PUBLIC}. This only affects documentation; access is enforced by permissions.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface ApiAudience {

    Audience value();

    enum Audience {
        /** Day-to-day tenant users: clerks, cashiers, managers. */
        PUBLIC,
        /** Tenant administration: users, roles, settings. */
        ADMIN,
        /** SaaS owner only (PLATFORM_SUPER_ADMIN). */
        PLATFORM
    }
}
