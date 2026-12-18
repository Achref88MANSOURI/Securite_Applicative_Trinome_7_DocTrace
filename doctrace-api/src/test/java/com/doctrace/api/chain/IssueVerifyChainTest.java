package com.doctrace.api.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.api.bootstrap.DocTraceConfig;
import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.issue.IssueFixture;
import com.doctrace.api.issue.IssuedCopy;
import com.doctrace.api.publish.PublicationService;
import com.doctrace.api.resource.RestHarness;
import com.doctrace.api.verify.DistributionMatch;
import com.doctrace.api.verify.Evidence;
import com.doctrace.api.verify.MarkReading;
import com.doctrace.api.verify.Verdict;
import com.doctrace.api.verify.VerificationResult;
import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import com.doctrace.document.watermark.MarkReader;
import com.doctrace.document.watermark.PageMarks;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The whole step-3 chain at service level, wired exactly as the REST layer wires it
 * ({@link DocTraceServices}): publish, grant, issue, deliver, verify.
 *
 * <p>Publishing needs an antivirus; none is connected yet, so this test turns on the
 * development switch, which the audit log records (SCAN_SKIPPED_DEV).
 */
class IssueVerifyChainTest {

    private static final UserId PUBLISHER = new UserId("publisher-1");
    private static final UserId READER = new UserId("reader-a");
    private static final UserId AUDITOR = new UserId("auditor-1");

    @TempDir
    Path keysDir;

    private DocTraceServices services;

    @BeforeEach
    void setUp() {
        Map<String, String> props = RestHarness.keystoreProperties(keysDir);
        props.put(DocTraceConfig.ALLOW_UNSCANNED_UPLOADS, "true");
        services = DocTraceServices.build(DocTraceConfig.from(props::get), Clock.systemUTC(),
                Executors.defaultThreadFactory());
        account(PUBLISHER, Role.PUBLISHER);
        account(READER, Role.READER);
        account(AUDITOR, Role.AUDITOR);
    }

    @AfterEach
    void tearDown() {
        services.close();
    }

    private void account(UserId user, Role role) {
        services.accounts().save(new Account(user, EnumSet.of(role), new ConfidentialityLevel(2), true));
    }

    private static byte[] deliver(IssuedCopy copy) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy.writeTo(out);
        return out.toByteArray();
    }

    /** Same pages and text, different bytes: what a recipient gets after re-saving the file. */
    private static byte[] edited(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            doc.getDocumentInformation().setTitle("forwarded copy");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static void assertNamesNobody(VerificationResult result) {
        String text = result.toString();
        for (UserId user : List.of(PUBLISHER, READER, AUDITOR)) {
            assertFalse(text.contains(user.value()), "the result must not name " + user);
        }
        assertEquals(VerificationResult.NOTICE, result.notice());
    }

    @Test
    void publishGrantIssueVerify() throws IOException {
        // 1. Publish
        PublicationService.Published published = services.publication()
                .publish(PUBLISHER, IssueFixture.pdf(3), 2);
        assertEquals(3, published.pages());

        // 2. Grant a download to the reader
        services.grants().add(AccessGrant.of(published.version().documentId(), READER,
                Instant.now().minusSeconds(60), null));

        // 3. Issue and deliver the marked copy
        IssuedCopy issued = services.issue().issue(READER, published.version().documentId());
        byte[] copy = deliver(issued);
        assertEquals(DistributionState.SERVER_COMPLETED, issued.state());
        List<PageMarks> pages = MarkReader.read(copy);
        assertEquals(3, pages.size());
        assertTrue(pages.stream().allMatch(p -> p.discreetMarks().size() == 3
                && p.discreetMarks().stream().allMatch(m -> m.distributionId().equals(issued.distributionId()))));

        // 4a. Verify the untouched copy: byte-for-byte, so it is matched by its fingerprint
        VerificationResult exact = services.verification().verify(AUDITOR, copy);
        assertEquals(Verdict.EXACT_MATCH, exact.verdict());
        assertEquals(List.of(issued.distributionId()),
                exact.matches().stream().map(DistributionMatch::distributionId).toList());
        assertTrue(exact.alerts().isEmpty());
        assertNamesNobody(exact);

        // 4b. Verify an edited copy: no longer the same bytes, still identified by its marks
        VerificationResult byMark = services.verification().verify(AUDITOR, edited(copy));
        assertEquals(Verdict.MARK_MATCH, byMark.verdict());
        assertEquals(MarkReading.READ, byMark.markReading());
        DistributionMatch match = byMark.matches().getFirst();
        assertEquals(issued.distributionId(), match.distributionId());
        assertEquals(published.version().documentId(), match.documentId());
        assertEquals(published.version().versionId(), match.versionId());
        assertEquals(Evidence.AUTHENTICATED_MARK, match.evidence());
        assertEquals(3, match.pagesWithMark());
        assertTrue(byMark.alerts().isEmpty());
        assertNamesNobody(byMark);

        // 4c. An unrelated PDF links to nothing
        VerificationResult unrelated = services.verification().verify(AUDITOR, IssueFixture.pdf(1));
        assertEquals(Verdict.INCONCLUSIVE, unrelated.verdict());
        assertEquals(MarkReading.READ, unrelated.markReading());
        assertTrue(unrelated.matches().isEmpty());
        assertTrue(unrelated.alerts().isEmpty());
        assertNamesNobody(unrelated);

        // Every step left its audit trace, and the dev switch is visible.
        List<AuditEvent> audit = services.auditLog().readAll();
        assertTrue(audit.stream().anyMatch(e -> e.type() == AuditEventType.PUBLICATION
                && "SCAN_SKIPPED_DEV".equals(e.detail())));
        assertTrue(audit.stream().anyMatch(e -> e.type() == AuditEventType.DISTRIBUTION));
        assertEquals(List.of("EXACT_MATCH", "MARK_MATCH", "INCONCLUSIVE"), audit.stream()
                .filter(e -> e.type() == AuditEventType.VERIFICATION).map(AuditEvent::detail).toList());
    }
}
