package com.doctrace.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.doctrace.api.bootstrap.NotConfiguredException;
import com.doctrace.api.capacity.CapacityException;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueFailedException;
import com.doctrace.api.publish.FileRejectedException;
import com.doctrace.api.publish.ScannerUnavailableException;
import com.doctrace.api.verify.VerificationFailedException;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.id.DistributionId;
import jakarta.ws.rs.NotAllowedException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

/** SR-16: every error is a fixed code; nothing internal leaks. */
class ErrorMapperTest {

    private final ErrorMapper mapper = new ErrorMapper();

    @Test
    void anUnexpectedErrorRevealsNothing() {
        Response r = mapper.toResponse(new IllegalStateException("jdbc:postgresql://db:5432 password=hunter2"));

        assertEquals(500, r.getStatus());
        assertEquals("{\"error\":\"internal_error\"}", r.getEntity());
        assertFalse(String.valueOf(r.getEntity()).contains("hunter2"));
    }

    @Test
    void capacityRefusalsCarryRetryAfter() {
        Response quota = mapper.toResponse(new CapacityException(CapacityException.Kind.QUOTA, 120));
        assertEquals(429, quota.getStatus());
        assertEquals("120", String.valueOf(quota.getHeaderString("Retry-After")));

        for (CapacityException.Kind kind : new CapacityException.Kind[] {CapacityException.Kind.BUSY,
                CapacityException.Kind.TIMEOUT}) {
            Response r = mapper.toResponse(new CapacityException(kind, 5));
            assertEquals(503, r.getStatus());
            assertEquals("5", r.getHeaderString("Retry-After"));
            assertEquals("{\"error\":\"service_unavailable\"}", r.getEntity());
        }
    }

    @Test
    void issueFailuresAre503WithoutTheirReasonExceptTheSteganographyRefusal() {
        Response failed = mapper.toResponse(new IssueFailedException(FailureReason.ORIGINAL_INTEGRITY_MISMATCH,
                DistributionId.random(), null));
        assertEquals(503, failed.getStatus());
        assertEquals("{\"error\":\"service_unavailable\"}", failed.getEntity());

        Response steg = mapper.toResponse(new IssueFailedException(FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED,
                DistributionId.random(), null));
        assertEquals(422, steg.getStatus());
        assertEquals("{\"error\":\"file_rejected\",\"reason\":\"STEGANOGRAPHY_NOT_IMPLEMENTED\"}", steg.getEntity());
    }

    @Test
    void otherMappings() {
        assertEquals(404, mapper.toResponse(new DocumentUnavailableException()).getStatus());
        assertEquals(413, mapper.toResponse(new FileRejectedException("TOO_LARGE", null)).getStatus());
        assertEquals(503, mapper.toResponse(new ScannerUnavailableException()).getStatus());
        assertEquals(503, mapper.toResponse(new NotConfiguredException("keystore missing at /secret/path")).getStatus());
        assertEquals(503, mapper.toResponse(new VerificationFailedException(new RuntimeException())).getStatus());
        assertEquals(405, mapper.toResponse(new NotAllowedException("GET")).getStatus());
        assertNull(mapper.toResponse(new DocumentUnavailableException()).getHeaderString("Retry-After"));
        assertFalse(String.valueOf(mapper.toResponse(new NotConfiguredException("keystore missing at /secret/path"))
                .getEntity()).contains("secret"));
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
