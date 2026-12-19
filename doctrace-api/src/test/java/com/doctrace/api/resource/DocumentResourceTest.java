package com.doctrace.api.resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.api.issue.IssueFixture;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.document.watermark.MarkReader;
import com.doctrace.document.watermark.PageMarks;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.jboss.resteasy.mock.MockHttpRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** POST /api/documents and GET /api/documents/{id}/download through the JAX-RS runtime. */
class DocumentResourceTest {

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

    private TextResponse publish(byte[] pdf) {
        return api.post("/documents?classification=2", RestHarness.PUBLISHER, "application/pdf", pdf);
    }

    private DocumentId publishAndGrant(byte[] pdf) {
        DocumentId id = publishAndGetId(pdf);
        api.services.grants().add(AccessGrant.of(id, RestHarness.READER, Instant.now().minusSeconds(60), null));
        return id;
    }

    private DocumentId publishAndGetId(byte[] pdf) {
        TextResponse r = publish(pdf);
        assertEquals(201, r.getStatus(), r.getContentAsString());
        Matcher m = Pattern.compile("\"documentId\":\"([0-9a-f-]{36})\"").matcher(r.getContentAsString());
        assertTrue(m.find());
        return DocumentId.parse(m.group(1));
    }

    private static void assertSecurityHeaders(TextResponse r) {
        assertEquals("no-store", r.getOutputHeaders().getFirst("Cache-Control"));
        assertEquals("no-cache", r.getOutputHeaders().getFirst("Pragma"));
        assertEquals("nosniff", r.getOutputHeaders().getFirst("X-Content-Type-Options"));
        assertEquals("DENY", r.getOutputHeaders().getFirst("X-Frame-Options"));
        assertEquals("default-src 'none'; frame-ancestors 'none'", r.getOutputHeaders().getFirst("Content-Security-Policy"));
    }

    private static byte[] withJavaScript() throws Exception {
        try (PDDocument d = Loader.loadPDF(IssueFixture.pdf(1))) {
            COSDictionary js = new COSDictionary();
            js.setItem(COSName.S, COSName.JAVA_SCRIPT);
            js.setItem(COSName.JS, new COSString("app.alert(1)"));
            d.getDocumentCatalog().getCOSObject().setItem(COSName.OPEN_ACTION, js);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            d.save(out);
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------------ publish

    @Test
    void aPublisherPublishesAPdf() {
        TextResponse r = publish(IssueFixture.pdf(2));

        assertEquals(201, r.getStatus());
        String body = r.getContentAsString();
        assertTrue(body.matches("\\{\"documentId\":\"[0-9a-f-]{36}\",\"versionId\":\"[0-9a-f-]{36}\","
                + "\"sha256\":\"[0-9a-f]{64}\",\"pages\":2,\"classification\":2}"), body);
        assertSecurityHeaders(r);
        assertTrue(api.services.auditLog().readAll().stream().anyMatch(e -> e.type() == AuditEventType.PUBLICATION
                && "SCAN_SKIPPED_DEV".equals(e.detail())), "the dev switch is visible in the audit log");
    }

    @Test
    void aPublisherListsOnlyOwnedDocumentsAndCanManageTheirGrants() {
        DocumentId id = publishAndGetId(IssueFixture.pdf(1));
        TextResponse list = api.get("/documents", RestHarness.PUBLISHER);

        assertEquals(200, list.getStatus(), list.getContentAsString());
        assertTrue(list.getContentAsString().contains("\"documentId\":\"" + id + "\""));
        assertTrue(list.getContentAsString().contains("\"owned\":true"));
        assertTrue(list.getContentAsString().contains("\"downloadable\":false"));
        assertEquals(404, api.get("/documents/" + id + "/grants", RestHarness.READER).getStatus());
    }

    @Test
    void anAuthorisedReaderListsOnlyDocumentsWithAnActiveGrant() {
        DocumentId allowed = publishAndGrant(IssueFixture.pdf(1));
        DocumentId denied = publishAndGetId(IssueFixture.pdf(2));

        TextResponse list = api.get("/documents", RestHarness.READER);

        assertEquals(200, list.getStatus(), list.getContentAsString());
        assertTrue(list.getContentAsString().contains("\"documentId\":\"" + allowed + "\""));
        assertFalse(list.getContentAsString().contains("\"documentId\":\"" + denied + "\""));
        assertTrue(list.getContentAsString().contains("\"downloadable\":true"));
    }

    @Test
    void publisherCanCreateInspectAndRevokeAnExplicitGrant() throws Exception {
        DocumentId id = publishAndGetId(IssueFixture.pdf(1));
        byte[] request = "{\"grantee\":\"reader-a\"}".getBytes(StandardCharsets.UTF_8);

        TextResponse created = api.post("/documents/" + id + "/grants", RestHarness.PUBLISHER,
                "application/json", request);

        assertEquals(201, created.getStatus(), created.getContentAsString());
        assertTrue(created.getContentAsString().contains("\"grantee\":\"reader-a\""));
        assertEquals(409, api.post("/documents/" + id + "/grants", RestHarness.PUBLISHER,
                "application/json", request).getStatus());
        assertEquals(200, api.get("/documents/" + id + "/grants", RestHarness.PUBLISHER).getStatus());
        assertEquals(200, api.get("/documents/" + id + "/download", RestHarness.READER).getStatus());

        Matcher grantId = Pattern.compile("\"grantId\":\"([0-9a-f-]{36})\"").matcher(created.getContentAsString());
        assertTrue(grantId.find());
        TextResponse revoked = api.call(org.jboss.resteasy.mock.MockHttpRequest
                .delete("/documents/" + id + "/grants/" + grantId.group(1))
                .header(TestIdentityFilter.HEADER, RestHarness.PUBLISHER.value()));

        assertEquals(204, revoked.getStatus());
        assertEquals(404, api.get("/documents/" + id + "/download", RestHarness.READER).getStatus());
    }

    @Test
    void grantCreationRejectsUnknownAccountsAndMalformedBodies() {
        DocumentId id = publishAndGetId(IssueFixture.pdf(1));

        assertEquals(404, api.post("/documents/" + id + "/grants", RestHarness.PUBLISHER,
                "application/json", "{\"grantee\":\"unknown-user\"}".getBytes(StandardCharsets.UTF_8)).getStatus());
        assertEquals(400, api.post("/documents/" + id + "/grants", RestHarness.PUBLISHER,
                "application/json", "{\"grantee\":false}".getBytes(StandardCharsets.UTF_8)).getStatus());
    }

    @Test
    void withoutAnIdentityTheAnswerIs401() {
        TextResponse r = api.post("/documents?classification=2", null, "application/pdf", IssueFixture.pdf(1));

        ProblemAssert.assertProblem(r, 401, "Unauthorized", null);
        assertEquals("Bearer", r.getOutputHeaders().getFirst("WWW-Authenticate"));
        assertSecurityHeaders(r);
    }

    @Test
    void aReaderCannotPublish() {
        TextResponse r = api.post("/documents?classification=2", RestHarness.READER, "application/pdf",
                IssueFixture.pdf(1));

        ProblemAssert.assertProblem(r, 403, "Forbidden", null);
    }

    @Test
    void aFileOverFiftyMegabytesIsRefusedWith413() throws Exception {
        byte[] big = new byte[50_000_001];
        System.arraycopy("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), 0, big, 0, 8);
        ProblemAssert.assertProblem(publish(big), 413, "Content Too Large", null);

        // A small body that declares a huge length is refused before it is read.
        MockHttpRequest lying = MockHttpRequest.post("/documents?classification=2").contentType("application/pdf")
                .content(IssueFixture.pdf(1));
        lying.header(TestIdentityFilter.HEADER, RestHarness.PUBLISHER.value());
        lying.header("Content-Length", "60000000");
        ProblemAssert.assertProblem(api.call(lying), 413, "Content Too Large", null);
    }

    @Test
    void anotherMediaTypeIsRefusedWith415() {
        TextResponse r = api.post("/documents?classification=2", RestHarness.PUBLISHER, "text/html",
                "<script>".getBytes());

        // Raised by the JAX-RS runtime, so answered by the shared SanitizedExceptionMapper.
        ProblemAssert.assertProblem(r, 415, "Request Failed", null);
        assertFalse(r.getContentAsString().contains("script"));
    }

    @Test
    void aPdfWithJavaScriptIsRefusedWithItsReason() throws Exception {
        TextResponse r = publish(withJavaScript());

        ProblemAssert.assertProblem(r, 422, "Unprocessable Content", "ACTIVE_CONTENT");
    }

    @Test
    void aPdfWithAnEligiblePngIsRefusedWithAClearReason() {
        TextResponse r = publish(IssueFixture.pdf(1, true));

        ProblemAssert.assertProblem(r, 422, "Unprocessable Content", "STEGANOGRAPHY_NOT_IMPLEMENTED");
    }

    @Test
    void aMissingOrInvalidClassificationIsRefusedWith400() {
        ProblemAssert.assertProblem(api.post("/documents", RestHarness.PUBLISHER, "application/pdf",
                IssueFixture.pdf(1)), 400, "Bad Request", null);
        ProblemAssert.assertProblem(api.post("/documents?classification=10", RestHarness.PUBLISHER,
                "application/pdf", IssueFixture.pdf(1)), 400, "Bad Request", null);
        TextResponse r = api.post("/documents?classification=abc", RestHarness.PUBLISHER, "application/pdf",
                IssueFixture.pdf(1));
        assertTrue(r.getStatus() == 400 || r.getStatus() == 404, "got " + r.getStatus());
        assertFalse(r.getContentAsString().contains("abc"));
    }

    @Test
    void byDefaultNothingIsPublishedBecauseNoAntivirusIsConnected(@TempDir Path other) {
        try (RestHarness strict = RestHarness.withKeys(other, false)) {
            TextResponse r = strict.post("/documents?classification=2", RestHarness.PUBLISHER, "application/pdf",
                    IssueFixture.pdf(1));

            ProblemAssert.assertProblem(r, 503, "Service Unavailable", null);
            assertNotNull(r.getOutputHeaders().getFirst("Retry-After"));
            assertTrue(strict.services.auditLog().readAll().stream()
                    .anyMatch(e -> "MALWARE_SCAN_UNAVAILABLE".equals(e.detail())));
        }
    }

    // ------------------------------------------------------------------ download

    @Test
    void anAuthorisedReaderDownloadsAMarkedCopy() {
        DocumentId id = publishAndGrant(IssueFixture.pdf(2));

        TextResponse r = api.get("/documents/" + id + "/download", RestHarness.READER);

        assertEquals(200, r.getStatus());
        assertEquals("application/pdf", String.valueOf(r.getOutputHeaders().getFirst("Content-Type")));
        assertTrue(String.valueOf(r.getOutputHeaders().getFirst("Content-Disposition"))
                .matches("attachment; filename=\"doctrace-[0-9a-f]{8}\\.pdf\""));
        assertSecurityHeaders(r);
        byte[] copy = r.getOutput();
        assertEquals(String.valueOf(copy.length), String.valueOf(r.getOutputHeaders().getFirst("Content-Length")));
        List<PageMarks> pages = MarkReader.read(copy);
        assertEquals(2, pages.size());
        assertTrue(pages.stream().allMatch(p -> p.discreetMarks().size() == 3 && !p.visibleLines().isEmpty()));
    }

    @Test
    void missingForbiddenMalformedAndUnknownRoutesAllLookTheSame() {
        DocumentId id = publishAndGrant(IssueFixture.pdf(1));

        List<TextResponse> answers = List.of(
                api.get("/documents/" + id + "/download", RestHarness.READER_B),           // forbidden
                api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER), // missing
                api.get("/documents/not-a-uuid/download", RestHarness.READER),             // malformed
                api.get("/documents/1-2-3-4-5/download", RestHarness.READER),              // non-canonical
                api.get("/nothing/here", RestHarness.READER));                             // unknown route

        for (TextResponse r : answers) {
            ProblemAssert.assertProblem(r, 404, "Not Found", null);
            assertSecurityHeaders(r);
            // Byte-for-byte the same body: the unknown route is answered by the shared mapper
            // (ProblemResponses.problem(404, ...)), the documents by ProblemResponses.notFound().
            assertArrayEquals(answers.get(0).getOutput(), r.getOutput());
        }
    }

    @Test
    void theThirtyFirstDownloadAttemptInAnHourIsRefusedWith429() {
        for (int i = 0; i < 30; i++) {
            assertEquals(404, api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER).getStatus());
        }

        TextResponse r = api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER);

        ProblemAssert.assertProblem(r, 429, "Too Many Requests", null);
        long retryAfter = Long.parseLong(String.valueOf(r.getOutputHeaders().getFirst("Retry-After")));
        assertTrue(retryAfter > 3500 && retryAfter <= 3601, "retry after " + retryAfter);
        // Another user is not affected.
        assertEquals(404, api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER_B).getStatus());
    }

    @Test
    void withoutKeysEveryServiceAnswers503ButIdentityIsStillCheckedFirst() {
        try (RestHarness unconfigured = RestHarness.withoutKeys()) {
            ProblemAssert.assertProblem(unconfigured.get("/documents/" + DocumentId.random() + "/download", null),
                    401, "Unauthorized", null);

            TextResponse r = unconfigured.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER);
            ProblemAssert.assertProblem(r, 503, "Service Unavailable", null);
            assertNotNull(r.getOutputHeaders().getFirst("Retry-After"));
            ProblemAssert.assertProblem(unconfigured.post("/documents?classification=2", RestHarness.PUBLISHER,
                    "application/pdf", IssueFixture.pdf(1)), 503, "Service Unavailable", null);
        }
    }
}
