package com.doctrace.api.web;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every error the API can return. The body is a fixed code, plus a reason code where the
 * caller is entitled to it; it never contains a stack trace, a message, or any input
 * (SR-16). All 404s share one body, so a forbidden document looks like a missing one.
 */
public enum ApiError {
    INVALID_REQUEST(400, "invalid_request"),
    UNAUTHENTICATED(401, "unauthenticated"),
    FORBIDDEN(403, "forbidden"),
    NOT_FOUND(404, "not_found"),
    METHOD_NOT_ALLOWED(405, "method_not_allowed"),
    NOT_ACCEPTABLE(406, "not_acceptable"),
    PAYLOAD_TOO_LARGE(413, "payload_too_large"),
    UNSUPPORTED_MEDIA_TYPE(415, "unsupported_media_type"),
    FILE_REJECTED(422, "file_rejected"),
    TOO_MANY_REQUESTS(429, "too_many_requests"),
    INTERNAL_ERROR(500, "internal_error"),
    SERVICE_UNAVAILABLE(503, "service_unavailable");

    private final int status;
    private final String code;

    ApiError(int status, String code) {
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Response.ResponseBuilder response() {
        return response(null);
    }

    /** @param reason an upper-case reason code the caller may see, or {@code null} */
    public Response.ResponseBuilder response(String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        if (reason != null) {
            body.put("reason", reason);
        }
        return Response.status(status).type(MediaType.APPLICATION_JSON_TYPE).entity(JsonWriter.write(body));
    }
}
