package com.doctrace.api.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks a serialized RFC 9457 Problem Details response: right media type, the status in the
 * body equal to the HTTP status, the expected title and reason, and NO other member, so
 * nothing internal (message, trace, input) can be in the body.
 */
final class ProblemAssert {

    private ProblemAssert() {
    }

    /** @param reason the expected {@code reason} member, or {@code null} if there must be none */
    static JsonObject assertProblem(TextResponse r, int status, String title, String reason) {
        assertEquals(status, r.getStatus());
        assertEquals("application/problem+json", String.valueOf(r.getOutputHeaders().getFirst("Content-Type")));
        JsonObject body;
        try (JsonReader reader = Json.createReader(new StringReader(r.getContentAsString()))) {
            body = reader.readObject();
        }
        assertEquals("about:blank", body.getString("type"));
        assertEquals(title, body.getString("title"));
        assertEquals(status, body.getInt("status"));
        Set<String> expected = new HashSet<>(Set.of("type", "title", "status"));
        if (reason != null) {
            expected.add("reason");
            assertEquals(reason, body.getString("reason"));
        }
        assertEquals(expected, body.keySet(), "unexpected members in " + r.getContentAsString());
        assertTrue(r.getContentAsString().length() < 200, "a problem body stays small: " + r.getContentAsString());
        return body;
    }
}
