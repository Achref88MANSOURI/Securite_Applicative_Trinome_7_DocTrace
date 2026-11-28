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

    private static final String NOT_FOUND = "{\"error\":\"not_found\"}";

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
        TextResponse r = publish(pdf);
        assertEquals(201, r.getStatus(), r.getContentAsString());
        Matcher m = Pattern.compile("\"documentId\":\"([0-9a-f-]{36})\"").matcher(r.getContentAsString());
        assertTrue(m.find());
        DocumentId id = DocumentId.parse(m.group(1));
        api.services.grants().add(AccessGrant.of(id, RestHarness.READER, Instant.now().minusSeconds(60), null));
        return id;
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
    void withoutAnIdentityTheAnswerIs401() {
        TextResponse r = api.post("/documents?classification=2", null, "application/pdf", IssueFixture.pdf(1));

        assertEquals(401, r.getStatus());
        assertEquals("{\"error\":\"unauthenticated\"}", r.getContentAsString());
        assertEquals("Bearer", r.getOutputHeaders().getFirst("WWW-Authenticate"));
        assertSecurityHeaders(r);
    }

    @Test
    void aReaderCannotPublish() {
        TextResponse r = api.post("/documents?classification=2", RestHarness.READER, "application/pdf",
                IssueFixture.pdf(1));

        assertEquals(403, r.getStatus());
        assertEquals("{\"error\":\"forbidden\"}", r.getContentAsString());
    }

    @Test
    void aFileOverFiftyMegabytesIsRefusedWith413() throws Exception {
        byte[] big = new byte[50_000_001];
        System.arraycopy("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), 0, big, 0, 8);
        assertEquals(413, publish(big).getStatus());

        // A small body that declares a huge length is refused before it is read.
        MockHttpRequest lying = MockHttpRequest.post("/documents?classification=2").contentType("application/pdf")
                .content(IssueFixture.pdf(1));
        lying.header(TestIdentityFilter.HEADER, RestHarness.PUBLISHER.value());
        lying.header("Content-Length", "60000000");
        assertEquals(413, api.call(lying).getStatus());
    }

    @Test
    void anotherMediaTypeIsRefusedWith415() {
        TextResponse r = api.post("/documents?classification=2", RestHarness.PUBLISHER, "text/html",
                "<script>".getBytes());

        assertEquals(415, r.getStatus());
        assertEquals("{\"error\":\"unsupported_media_type\"}", r.getContentAsString());
    }

    @Test
    void aPdfWithJavaScriptIsRefusedWithItsReason() throws Exception {
        TextResponse r = publish(withJavaScript());

        assertEquals(422, r.getStatus());
        assertEquals("{\"error\":\"file_rejected\",\"reason\":\"ACTIVE_CONTENT\"}", r.getContentAsString());
    }

    @Test
    void aPdfWithAnEligiblePngIsRefusedWithAClearReason() {
        TextResponse r = publish(IssueFixture.pdf(1, true));

        assertEquals(422, r.getStatus());
        assertEquals("{\"error\":\"file_rejected\",\"reason\":\"STEGANOGRAPHY_NOT_IMPLEMENTED\"}", r.getContentAsString());
    }

    @Test
    void aMissingOrInvalidClassificationIsRefusedWith400() {
        assertEquals(400, api.post("/documents", RestHarness.PUBLISHER, "application/pdf", IssueFixture.pdf(1)).getStatus());
        assertEquals(400, api.post("/documents?classification=10", RestHarness.PUBLISHER, "application/pdf",
                IssueFixture.pdf(1)).getStatus());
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

            assertEquals(503, r.getStatus());
            assertEquals("{\"error\":\"service_unavailable\"}", r.getContentAsString());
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
            assertEquals(404, r.getStatus());
            assertEquals(NOT_FOUND, r.getContentAsString());
            assertSecurityHeaders(r);
        }
        assertArrayEquals(answers.get(0).getOutput(), answers.get(1).getOutput());
    }

    @Test
    void theThirtyFirstDownloadAttemptInAnHourIsRefusedWith429() {
        for (int i = 0; i < 30; i++) {
            assertEquals(404, api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER).getStatus());
        }

        TextResponse r = api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER);

        assertEquals(429, r.getStatus());
        assertEquals("{\"error\":\"too_many_requests\"}", r.getContentAsString());
        long retryAfter = Long.parseLong(String.valueOf(r.getOutputHeaders().getFirst("Retry-After")));
        assertTrue(retryAfter > 3500 && retryAfter <= 3601, "retry after " + retryAfter);
        // Another user is not affected.
        assertEquals(404, api.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER_B).getStatus());
    }

    @Test
    void withoutKeysEveryServiceAnswers503ButIdentityIsStillCheckedFirst() {
        try (RestHarness unconfigured = RestHarness.withoutKeys()) {
            assertEquals(401, unconfigured.get("/documents/" + DocumentId.random() + "/download", null).getStatus());

            TextResponse r = unconfigured.get("/documents/" + DocumentId.random() + "/download", RestHarness.READER);
            assertEquals(503, r.getStatus());
            assertEquals("{\"error\":\"service_unavailable\"}", r.getContentAsString());
            assertEquals(503, unconfigured.post("/documents?classification=2", RestHarness.PUBLISHER,
                    "application/pdf", IssueFixture.pdf(1)).getStatus());
        }
    }
}
