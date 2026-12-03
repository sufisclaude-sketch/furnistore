package com.furnistore.commons.security;

import org.springframework.security.access.AccessDeniedException;

/** An administrative permission was used without a second authentication factor in the token. */
public class MfaRequiredException extends AccessDeniedException {

    public MfaRequiredException(String permission) {
        super("'" + permission + "' requires signing in with multi-factor authentication");
    }
}
