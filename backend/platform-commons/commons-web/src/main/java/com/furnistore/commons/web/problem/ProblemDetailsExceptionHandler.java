package com.furnistore.commons.web.problem;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.RetryLaterException;
import com.furnistore.commons.core.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Comparator;
import java.util.List;

/**
 * Turns every error into an RFC 9457 {@code application/problem+json} response with a stable
 * {@code code}, the {@code traceId} and, for validation errors, the list of field violations.
 *
 * <p>Security rules (CLAUDE.md): no stack traces, no exception messages from unexpected errors, no
 * internal identifiers. Unexpected exceptions are logged with the trace id and answered with a
 * generic 500.
 */
@RestControllerAdvice
public class ProblemDetailsExceptionHandler extends ResponseEntityExceptionHandler {

    static final String PROBLEM_TYPE_PREFIX = ProblemResponses.PROBLEM_TYPE_PREFIX;
    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsExceptionHandler.class);

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ProblemDetail> handleDomainException(DomainException ex, NativeWebRequest request) {
        ErrorCode code = ex.errorCode();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(code.httpStatus()), ex.detail());
        ResponseEntity<ProblemDetail> response = build(problem, code, request);
        if (ex instanceof RetryLaterException retry) {
            return ResponseEntity.status(response.getStatusCode())
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retry.retryAfter().toSeconds())))
                    .body(response.getBody());
        }
        return response;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex, NativeWebRequest request) {
        List<ApiProblem.Violation> violations = ex.getConstraintViolations().stream()
                .map(v -> new ApiProblem.Violation(v.getPropertyPath().toString(), v.getMessage()))
                .sorted(Comparator.comparing(ApiProblem.Violation::field))
                .toList();
        return validationProblem(violations, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, NativeWebRequest request) {
        log.error("Unexpected error on {} (traceId={})", path(request), traceId(), ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred. Quote the trace id when reporting it.");
        return build(problem, CommonErrorCode.INTERNAL_ERROR, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiProblem.Violation> violations = ex.getBindingResult().getAllErrors().stream()
                .map(error -> new ApiProblem.Violation(
                        error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName(),
                        error.getDefaultMessage()))
                .sorted(Comparator.comparing(ApiProblem.Violation::field))
                .toList();
        return widen(validationProblem(violations, (NativeWebRequest) request));
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiProblem.Violation> violations = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new ApiProblem.Violation(
                                result.getMethodParameter().getParameterName(), error.getDefaultMessage())))
                .sorted(Comparator.comparing(ApiProblem.Violation::field))
                .toList();
        return widen(validationProblem(violations, (NativeWebRequest) request));
    }

    /** Framework exceptions (404, 405, 415, unreadable body...): keep Spring's status, add our members. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = body instanceof ProblemDetail pd ? pd : ProblemDetail.forStatus(statusCode);
        ErrorCode code = codeFor(statusCode);
        if (statusCode.is5xxServerError()) {
            log.error("Server error on {} (traceId={})", path((NativeWebRequest) request), traceId(), ex);
            problem.setDetail("An unexpected error occurred. Quote the trace id when reporting it.");
        }
        enrich(problem, code, (NativeWebRequest) request);
        return new ResponseEntity<>(problem, headers, statusCode);
    }

    private ResponseEntity<ProblemDetail> validationProblem(List<ApiProblem.Violation> violations, NativeWebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "One or more fields are invalid.");
        problem.setProperty("errors", violations);
        return build(problem, CommonErrorCode.VALIDATION_FAILED, request);
    }

    private ResponseEntity<ProblemDetail> build(ProblemDetail problem, ErrorCode code, NativeWebRequest request) {
        enrich(problem, code, request);
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    private void enrich(ProblemDetail problem, ErrorCode code, NativeWebRequest request) {
        ProblemResponses.enrich(problem, code, path(request));
    }

    static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> CommonErrorCode.MALFORMED_REQUEST;
            case 401 -> CommonErrorCode.UNAUTHENTICATED;
            case 403 -> CommonErrorCode.ACCESS_DENIED;
            case 404 -> CommonErrorCode.RESOURCE_NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> CommonErrorCode.NOT_ACCEPTABLE;
            case 409 -> CommonErrorCode.CONFLICT;
            case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 422 -> CommonErrorCode.BUSINESS_RULE_VIOLATION;
            case 429 -> CommonErrorCode.RATE_LIMITED;
            case 503 -> CommonErrorCode.SERVICE_UNAVAILABLE;
            default -> status.is4xxClientError() ? CommonErrorCode.MALFORMED_REQUEST : CommonErrorCode.INTERNAL_ERROR;
        };
    }

    private static String path(NativeWebRequest request) {
        HttpServletRequest servletRequest = request.getNativeRequest(HttpServletRequest.class);
        return servletRequest != null ? servletRequest.getRequestURI() : "/";
    }

    private static @Nullable String traceId() {
        return MDC.get("traceId");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResponseEntity<Object> widen(ResponseEntity<ProblemDetail> response) {
        return (ResponseEntity) response;
    }
}
