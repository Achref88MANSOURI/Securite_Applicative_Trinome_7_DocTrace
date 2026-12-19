package com.doctrace.api.web;

import com.doctrace.api.auth.ProblemResponses;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Every error our domain code can produce, as RFC 9457 Problem Details built by the shared
 * {@link ProblemResponses}, so the whole API answers in one format (SR-16). A body holds
 * only {@code type}, {@code title} and {@code status}, plus a {@code reason} extension member
 * where the caller is entitled to one; never a message, a stack trace or any input.
 *
 * <p>401, 403 and 404 are exactly the shared responses, so a forbidden document returns the
 * very same 404 as an unknown route.
 */
public enum ApiError {
    INVALID_REQUEST(400, "Bad Request"),
    UNAUTHENTICATED(401, "Unauthorized"),
    FORBIDDEN(403, "Forbidden"),
    NOT_FOUND(404, "Not Found"),
    CONFLICT(409, "Conflict"),
    PAYLOAD_TOO_LARGE(413, "Content Too Large"),
    FILE_REJECTED(422, "Unprocessable Content"),
    TOO_MANY_REQUESTS(429, "Too Many Requests"),
    INTERNAL_ERROR(500, "Internal Server Error"),
    SERVICE_UNAVAILABLE(503, "Service Unavailable");

    /** Reason codes are upper-case identifiers; anything else is dropped, never echoed. */
    private static final Pattern REASON = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private final int status;
    private final String title;

    ApiError(int status, String title) {
        this.status = status;
        this.title = title;
    }

    public int status() {
        return status;
    }

    public String title() {
        return title;
    }

    /** The shared Problem Details response for this error. */
    public Response response() {
        return switch (this) {
            case UNAUTHENTICATED -> ProblemResponses.unauthenticated();
            case FORBIDDEN -> ProblemResponses.forbidden();
            case NOT_FOUND -> ProblemResponses.notFound();
            default -> ProblemResponses.problem(status, title);
        };
    }

    /** Adds a {@code reason} extension member (RFC 9457 section 3.2). */
    public Response withReason(String reason) {
        Response base = response();
        if (reason == null || !REASON.matcher(reason).matches() || !(base.getEntity() instanceof Map<?, ?> problem)) {
            return base;
        }
        Map<Object, Object> body = new LinkedHashMap<>(problem);
        body.put("reason", reason);
        return Response.fromResponse(base).entity(body).build();
    }

    /** Adds a Retry-After header, in seconds (used on 429 and 503). */
    public Response withRetryAfter(long seconds) {
        return Response.fromResponse(response()).header(HttpHeaders.RETRY_AFTER, Math.max(1, seconds)).build();
    }
}
