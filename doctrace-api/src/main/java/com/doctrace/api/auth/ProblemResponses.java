package com.doctrace.api.auth;

import jakarta.ws.rs.core.Response;
import java.util.Map;

/** Sanitized RFC 9457 Problem Details with no internal exception information. */
public final class ProblemResponses {
    private ProblemResponses() { }
    public static Response forbidden() { return problem(403, "Forbidden"); }
    public static Response unauthenticated() { return problem(401, "Unauthorized"); }
    public static Response notFound() { return problem(404, "Not Found"); }

    public static Response problem(int status, String title) {
        return Response.status(status)
                .type("application/problem+json")
                .header("Cache-Control", "no-store, private")
                .header("X-Content-Type-Options", "nosniff")
                .entity(Map.of("type", "about:blank", "title", title, "status", status))
                .build();
    }
}
