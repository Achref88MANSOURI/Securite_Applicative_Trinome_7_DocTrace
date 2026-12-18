package com.doctrace.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.doctrace.api.auth.ProblemResponses;
import com.doctrace.api.auth.SanitizedExceptionMapper;
import com.doctrace.api.bootstrap.NotConfiguredException;
import com.doctrace.api.capacity.CapacityException;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueFailedException;
import com.doctrace.api.publish.FileRejectedException;
import com.doctrace.api.publish.PublicationRefusedException;
import com.doctrace.api.publish.ScannerUnavailableException;
import com.doctrace.api.verify.VerificationFailedException;
import com.doctrace.api.verify.VerificationRefusedException;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.DocTraceException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.security.keys.KeyUnavailableException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** SR-16: every error is Problem Details with a fixed title; nothing internal leaks. */
class ErrorMapperTest {

    private static final String SECRET = "jdbc:postgresql://db:5432 password=hunter2";

    private final ErrorMapper mapper = new ErrorMapper();

    /**
     * The entity is exactly type/title/status (+ reason when expected), with the media type
     * application/problem+json, and nothing in the body or headers contains {@code mustNotContain}.
     */
    private static void assertProblem(Response r, int status, String title, String reason, String mustNotContain) {
        assertEquals(status, r.getStatus());
        assertEquals("application/problem+json", String.valueOf(r.getMediaType()));
        Map<?, ?> body = assertInstanceOf(Map.class, r.getEntity());
        assertEquals("about:blank", body.get("type"));
        assertEquals(title, body.get("title"));
        assertEquals(status, body.get("status"));
        Set<Object> expected = new HashSet<>(Set.of("type", "title", "status"));
        if (reason != null) {
            expected.add("reason");
            assertEquals(reason, body.get("reason"));
        }
        assertEquals(expected, body.keySet());
        if (mustNotContain != null) {
            assertFalse(String.valueOf(body).contains(mustNotContain));
            assertFalse(String.valueOf(r.getHeaders()).contains(mustNotContain));
        }
    }

    @Test
    void errorMapperOnlyClaimsDomainExceptions() {
        Type mapped = null;
        for (Type type : ErrorMapper.class.getGenericInterfaces()) {
            if (type instanceof ParameterizedType p && p.getRawType() == ExceptionMapper.class) {
                mapped = p.getActualTypeArguments()[0];
            }
        }
        assertSame(DocTraceException.class, mapped,
                "ErrorMapper must be typed on DocTraceException so the shared mapper keeps everything else");
    }

    @Test
    void anUnmappedDomainExceptionRevealsNothing() {
        assertProblem(mapper.toResponse(new ConflictException(SECRET)), 500, "Internal Server Error", null, "hunter2");
    }

    @Test
    void aNonDomainExceptionRevealsNothingThroughTheSharedMapper() {
        assertProblem(new SanitizedExceptionMapper().toResponse(new IllegalStateException(SECRET)),
                500, "Internal Server Error", null, "hunter2");
    }

    @Test
    void aJvmErrorRevealsNothingThroughTheFallback() {
        assertProblem(new ThrowableFallbackMapper().toResponse(new StackOverflowError(SECRET)),
                500, "Internal Server Error", null, "hunter2");
    }

    @Test
    void capacityRefusalsCarryRetryAfter() {
        Response quota = mapper.toResponse(new CapacityException(CapacityException.Kind.QUOTA, 120));
        assertProblem(quota, 429, "Too Many Requests", null, null);
        assertEquals("120", quota.getHeaderString("Retry-After"));

        for (CapacityException.Kind kind : new CapacityException.Kind[] {CapacityException.Kind.BUSY,
                CapacityException.Kind.TIMEOUT}) {
            Response r = mapper.toResponse(new CapacityException(kind, 5));
            assertProblem(r, 503, "Service Unavailable", null, null);
            assertEquals("5", r.getHeaderString("Retry-After"));
        }
    }

    @Test
    void issueFailuresAre503WithoutTheirReasonExceptTheSteganographyRefusal() {
        Response failed = mapper.toResponse(new IssueFailedException(FailureReason.ORIGINAL_INTEGRITY_MISMATCH,
                DistributionId.random(), null));
        assertProblem(failed, 503, "Service Unavailable", null, "INTEGRITY");
        assertEquals("5", failed.getHeaderString("Retry-After"));

        Response steg = mapper.toResponse(new IssueFailedException(FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED,
                DistributionId.random(), null));
        assertProblem(steg, 422, "Unprocessable Content", "STEGANOGRAPHY_NOT_IMPLEMENTED", null);
    }

    @Test
    void theDocumentNotFoundIsExactlyTheSharedNotFound() {
        Response ours = mapper.toResponse(new DocumentUnavailableException());
        Response shared = ProblemResponses.notFound();

        assertEquals(shared.getStatus(), ours.getStatus());
        assertEquals(shared.getMediaType(), ours.getMediaType());
        assertEquals(shared.getEntity(), ours.getEntity());
        assertEquals(shared.getHeaders(), ours.getHeaders());
        assertNull(ours.getHeaderString("Retry-After"));
    }

    @Test
    void otherMappings() {
        Response unauthenticated = mapper.toResponse(new NotAuthenticatedException());
        assertProblem(unauthenticated, 401, "Unauthorized", null, null);
        assertEquals("Bearer", unauthenticated.getHeaderString("WWW-Authenticate"));

        assertProblem(mapper.toResponse(new PublicationRefusedException()), 403, "Forbidden", null, null);
        assertProblem(mapper.toResponse(new VerificationRefusedException()), 403, "Forbidden", null, null);
        assertProblem(mapper.toResponse(new PayloadTooLargeException()), 413, "Content Too Large", null, null);
        assertProblem(mapper.toResponse(new FileRejectedException("TOO_LARGE", null)), 413, "Content Too Large", null, null);
        assertProblem(mapper.toResponse(new FileRejectedException("ACTIVE_CONTENT", null)),
                422, "Unprocessable Content", "ACTIVE_CONTENT", null);
        assertProblem(mapper.toResponse(new InvalidInputException("value " + SECRET + " is invalid")),
                400, "Bad Request", null, "hunter2");

        for (DocTraceException e : new DocTraceException[] {new ScannerUnavailableException(),
                new NotConfiguredException("keystore missing at /secret/path"),
                new KeyUnavailableException("alias /secret/path"),
                new VerificationFailedException(new RuntimeException(SECRET))}) {
            Response r = mapper.toResponse(e);
            assertProblem(r, 503, "Service Unavailable", null, "secret");
            assertFalse(String.valueOf(r.getEntity()).contains("hunter2"));
            assertEquals(true, r.getHeaderString("Retry-After") != null);
        }
    }

    @Test
    void aReasonThatIsNotACleanCodeIsDroppedNotEchoed() {
        assertProblem(mapper.toResponse(new FileRejectedException("<script>alert(1)</script>", null)),
                422, "Unprocessable Content", null, "script");
    }

    @Test
    void jsonOutputIsEscaped() {
        assertEquals("\"a\\\"b\\\\c\\u003cscript\\u003e\\u00e9\\n\"", JsonWriter.write("a\"b\\c<script>é\n"));
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("n", 1);
        map.put("l", java.util.Arrays.asList(true, null));
        assertEquals("{\"n\":1,\"l\":[true,null]}", JsonWriter.write(map));
    }
}
