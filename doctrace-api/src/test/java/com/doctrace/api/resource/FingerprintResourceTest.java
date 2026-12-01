package com.doctrace.api.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.api.issue.IssueFixture;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.AccessGrant;
import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** POST /api/fingerprint/check through the JAX-RS runtime. */
class FingerprintResourceTest {

    @TempDir
    Path dir;

    private RestHarness api;

    @BeforeEach
    void setUp() {
        api = RestHarness.withKeys(dir, true);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    private byte[] downloadedCopy() {
        TextResponse published = api.post("/documents?classification=2", RestHarness.PUBLISHER,
                "application/pdf", IssueFixture.pdf(1));
        Matcher m = Pattern.compile("\"documentId\":\"([0-9a-f-]{36})\"").matcher(published.getContentAsString());
        assertTrue(m.find());
        DocumentId id = DocumentId.parse(m.group(1));
        api.services.grants().add(AccessGrant.of(id, RestHarness.READER, Instant.now().minusSeconds(60), null));
        TextResponse download = api.get("/documents/" + id + "/download", RestHarness.READER);
        assertEquals(200, download.getStatus());
        return download.getOutput();
    }

    @Test
    void anAuditorIdentifiesTheDistributionWithoutANameInTheAnswer() {
        byte[] copy = downloadedCopy();

        TextResponse r = api.post("/fingerprint/check", RestHarness.AUDITOR, "application/pdf", copy);

        assertEquals(200, r.getStatus());
        String body = r.getContentAsString();
        assertTrue(body.contains("\"verdict\":\"EXACT_MATCH\""), body);
        assertTrue(body.contains("\"evidence\":\"EXACT_FINGERPRINT\""), body);
        assertTrue(body.contains("\"state\":\"SERVER_COMPLETED\""), body);
        assertTrue(body.contains("\"alerts\":[]"), body);
        assertTrue(body.contains("\"notice\":\"A match links this file to a technical distribution record."), body);
        assertFalse(body.contains("reader-a"), "the answer never names a person");
        assertEquals("no-store", r.getOutputHeaders().getFirst("Cache-Control"));
    }

    @Test
    void aFileThatIsNotAPdfCanBeCheckedAsOctetStream() {
        TextResponse r = api.post("/fingerprint/check", RestHarness.AUDITOR, "application/octet-stream",
                "just some bytes".getBytes());

        assertEquals(200, r.getStatus());
        assertTrue(r.getContentAsString().contains("\"verdict\":\"INCONCLUSIVE\""));
        assertTrue(r.getContentAsString().contains("\"markReading\":\"NOT_A_PDF\""));
    }

    @Test
    void onlyAnAuditorMayCheck() {
        TextResponse r = api.post("/fingerprint/check", RestHarness.READER, "application/pdf", IssueFixture.pdf(1));

        ProblemAssert.assertProblem(r, 403, "Forbidden", null);
        ProblemAssert.assertProblem(api.post("/fingerprint/check", null, "application/pdf", IssueFixture.pdf(1)),
                401, "Unauthorized", null);
    }

    @Test
    void aFileOverTheLimitIsRefusedWith413() {
        byte[] big = new byte[52_000_001];

        ProblemAssert.assertProblem(api.post("/fingerprint/check", RestHarness.AUDITOR, "application/octet-stream",
                big), 413, "Content Too Large", null);
    }

    @Test
    void anEmptyBodyIsRefusedWith400() {
        ProblemAssert.assertProblem(api.post("/fingerprint/check", RestHarness.AUDITOR, "application/pdf",
                new byte[0]), 400, "Bad Request", null);
    }
}
