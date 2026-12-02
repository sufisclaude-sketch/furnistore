package com.furnistore.commons.web.problem;

import io.swagger.v3.oas.annotations.media.Schema;

import java.net.URI;
import java.util.List;

/**
 * OpenAPI description of the RFC 9457 problem body every endpoint returns on error.
 * The runtime body is a Spring {@code ProblemDetail}; this record only documents its shape.
 */
@Schema(name = "Problem", description = "RFC 9457 problem details, returned as application/problem+json")
public record ApiProblem(
        @Schema(description = "Problem type URI", example = "urn:furnistore:problem:insufficient-stock")
        URI type,
        @Schema(description = "Short, generic summary", example = "Business rule violated")
        String title,
        @Schema(description = "HTTP status code", example = "422")
        int status,
        @Schema(description = "Explanation for this occurrence, safe to show to users",
                example = "Only 2 units of '3-seater L-shape sofa, grey fabric' are available at Riyadh Showroom")
        String detail,
        @Schema(description = "Request path", example = "/api/v1/invoices")
        URI instance,
        @Schema(description = "Stable machine-readable error code", example = "INSUFFICIENT_STOCK")
        String code,
        @Schema(description = "Trace id to quote to support", example = "4bf92f3577b34da6a3ce929d0e0e4736")
        String traceId,
        @Schema(description = "Field violations, present when code is VALIDATION_FAILED")
        List<Violation> errors) {

    @Schema(name = "ProblemViolation", description = "One invalid field")
    public record Violation(
            @Schema(example = "lines[0].quantity") String field,
            @Schema(example = "must be greater than 0") String message) {
    }
}
