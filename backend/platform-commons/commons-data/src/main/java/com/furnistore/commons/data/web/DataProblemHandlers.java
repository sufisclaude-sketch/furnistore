package com.furnistore.commons.data.web;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.web.problem.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * RFC 9457 answers for persistence conflicts, ahead of the generic 500 handler in commons-web:
 * optimistic-lock failures become 409 {@code CONCURRENT_MODIFICATION}; constraint violations that
 * slipped past validation (e.g. a duplicate code inserted concurrently) become 409 {@code CONFLICT}.
 * Database messages are never shown to the caller.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class DataProblemHandlers {

    private static final Logger log = LoggerFactory.getLogger(DataProblemHandlers.class);

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> concurrentModification(OptimisticLockingFailureException ex, HttpServletRequest request) {
        return respond(ProblemResponses.problem(CommonErrorCode.CONCURRENT_MODIFICATION,
                "Someone else changed this record. Reload it and try again.", request.getRequestURI()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> integrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Constraint violation on {}: {}", request.getRequestURI(), ex.getMostSpecificCause().getClass().getSimpleName());
        return respond(ProblemResponses.problem(CommonErrorCode.CONFLICT,
                "The change conflicts with existing data.", request.getRequestURI()));
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }
}
