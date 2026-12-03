package com.furnistore.commons.web.problem;

import com.furnistore.commons.core.error.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds RFC 9457 problem responses in one consistent shape, for controllers (via
 * {@link ProblemDetailsExceptionHandler}) and for servlet filters that answer before Spring MVC
 * (authentication, tenant and branch checks, rate limits).
 */
public final class ProblemResponses {

    public static final String PROBLEM_TYPE_PREFIX = "urn:furnistore:problem:";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ProblemResponses() {
    }

    /** A {@link ProblemDetail} with type, title, instance, {@code code} and {@code traceId} filled in. */
    public static ProblemDetail problem(ErrorCode code, String detail, String path) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(code.httpStatus()), detail);
        enrich(problem, code, path);
        return problem;
    }

    static void enrich(ProblemDetail problem, ErrorCode code, String path) {
        problem.setType(typeOf(code));
        problem.setTitle(code.title());
        problem.setInstance(URI.create(path));
        problem.setProperty("code", code.code());
        String traceId = traceId();
        if (traceId != null) {
            problem.setProperty("traceId", traceId);
        }
    }

    /** Writes the problem directly to the servlet response (for filters). */
    public static void write(HttpServletResponse response, ErrorCode code, String detail, String path)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", typeOf(code).toString());
        body.put("title", code.title());
        body.put("status", code.httpStatus());
        body.put("detail", detail);
        body.put("instance", path);
        body.put("code", code.code());
        String traceId = traceId();
        if (traceId != null) {
            body.put("traceId", traceId);
        }
        response.setStatus(code.httpStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(JSON.writeValueAsString(body));
    }

    private static URI typeOf(ErrorCode code) {
        return URI.create(PROBLEM_TYPE_PREFIX + code.code().toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    private static @Nullable String traceId() {
        return MDC.get("traceId");
    }
}
