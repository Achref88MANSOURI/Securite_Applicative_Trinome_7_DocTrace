package com.doctrace.api.resource;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.doctrace.api.auth.SanitizedExceptionMapper;
import com.doctrace.api.capacity.CapacityException;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueFixture;
import com.doctrace.api.web.ErrorMapper;
import com.doctrace.api.web.ThrowableFallbackMapper;
import com.doctrace.core.id.DocumentId;
import jakarta.ws.rs.NotFoundException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * With both mappers registered, as in WildFly, a domain exception thrown inside a resource must
 * come out with its real status, not as a 500 from the shared Exception mapper. This is the gap
 * that hid the mapper clash: the harness used to register only ErrorMapper.
 */
class ExceptionMapperPrecedenceTest {

    @TempDir
    Path dir;

    @Test
    void domainExceptionsThrownInsideResourcesKeepTheirRealStatus() {
        try (RestHarness api = RestHarness.withKeys(dir, true)) {
            // DocumentUnavailableException from IssueService -> 404, not 500
            ProblemAssert.assertProblem(api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER),
                    404, "Not Found", null);

            // FileRejectedException from PublicationService -> 422 with its reason, not 500
            ProblemAssert.assertProblem(api.post("/documents?classification=2", RestHarness.PUBLISHER,
                    "application/pdf", IssueFixture.pdf(1, true)), 422, "Unprocessable Content",
                    "STEGANOGRAPHY_NOT_IMPLEMENTED");

            // CapacityException(QUOTA) from UserQuota -> 429, not 500
            for (int i = 0; i < 29; i++) {
                api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER);
            }
            ProblemAssert.assertProblem(api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER),
                    429, "Too Many Requests", null);
        }
        try (RestHarness unconfigured = RestHarness.withoutKeys()) {
            // NotConfiguredException -> 503, not 500
            ProblemAssert.assertProblem(unconfigured.get("/documents/" + DocumentId.random() + "/download",
                    RestHarness.READER), 503, "Service Unavailable", null);
        }
    }

    @Test
    void theRuntimePicksTheIntendedMapperForEachKindOfFailure() {
        try (RestHarness api = RestHarness.withoutKeys()) {
            assertInstanceOf(ErrorMapper.class, api.exceptionMapperFor(DocumentUnavailableException.class));
            assertInstanceOf(ErrorMapper.class, api.exceptionMapperFor(CapacityException.class));
            assertInstanceOf(SanitizedExceptionMapper.class, api.exceptionMapperFor(IllegalStateException.class));
            assertInstanceOf(SanitizedExceptionMapper.class, api.exceptionMapperFor(NotFoundException.class));
            assertInstanceOf(ThrowableFallbackMapper.class, api.exceptionMapperFor(StackOverflowError.class));
        }
    }
}
