package com.furnistore.commons.security.web;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.security.MfaRequiredException;
import com.furnistore.commons.web.problem.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

/**
 * RFC 9457 answers for security failures, both in the filter chain (entry point, access-denied
 * handler) and inside controllers (method security throws through Spring MVC). Generic texts only.
 */
public final class SecurityProblemHandlers {

    static final String UNAUTHENTICATED_DETAIL = "Sign in, or send a valid access token";
    static final String DENIED_DETAIL = "You do not have permission for this action";

    private SecurityProblemHandlers() {
    }

    public static AuthenticationEntryPoint entryPoint() {
        return (request, response, exception) -> unauthenticated(request, response);
    }

    public static AccessDeniedHandler accessDeniedHandler() {
        return (request, response, exception) -> denied(request, response, exception);
    }

    static void unauthenticated(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        ProblemResponses.write(response, CommonErrorCode.UNAUTHENTICATED, UNAUTHENTICATED_DETAIL, request.getRequestURI());
    }

    static void denied(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        if (exception instanceof MfaRequiredException mfa) {
            ProblemResponses.write(response, CommonErrorCode.MFA_REQUIRED, mfa.getMessage(), request.getRequestURI());
        } else {
            ProblemResponses.write(response, CommonErrorCode.ACCESS_DENIED, DENIED_DETAIL, request.getRequestURI());
        }
    }

    /** Takes precedence over the generic handler in commons-web for security exceptions. */
    @RestControllerAdvice
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public static class Advice {

        @ExceptionHandler(MfaRequiredException.class)
        ResponseEntity<ProblemDetail> mfaRequired(MfaRequiredException ex, HttpServletRequest request) {
            return respond(ProblemResponses.problem(CommonErrorCode.MFA_REQUIRED, ex.getMessage(), request.getRequestURI()));
        }

        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<ProblemDetail> denied(AccessDeniedException ex, HttpServletRequest request) {
            return respond(ProblemResponses.problem(CommonErrorCode.ACCESS_DENIED, DENIED_DETAIL, request.getRequestURI()));
        }

        @ExceptionHandler(AuthenticationException.class)
        ResponseEntity<ProblemDetail> unauthenticated(AuthenticationException ex, HttpServletRequest request) {
            return respond(ProblemResponses.problem(CommonErrorCode.UNAUTHENTICATED, UNAUTHENTICATED_DETAIL,
                    request.getRequestURI()));
        }

        private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
            return ResponseEntity.status(problem.getStatus()).body(problem);
        }
    }
}
