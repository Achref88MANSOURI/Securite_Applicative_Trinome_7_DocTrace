package com.doctrace.api.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.api.issue.IssueFailedException;
import com.doctrace.api.issue.IssueFixture;
import com.doctrace.api.issue.IssuedCopy;
import com.doctrace.api.issue.Marker;
import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.ProofTag;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Role;
import com.doctrace.document.watermark.MarkPosition;
import com.doctrace.document.watermark.MarkingRequest;
import com.doctrace.document.watermark.PdfWatermarker;
import com.doctrace.security.crypto.Fingerprints;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Verification of suspect files. Copies are produced by the real issue pipeline, and each
 * record is brought into each of the seven states the way it would happen in production.
 */
class VerificationServiceTest {

    private static final UserId AUDITOR = new UserId("auditor-1");

    @TempDir
    Path keysDir;

    private IssueFixture f;
    private DocumentVersion doc;
    private VerificationService verifier;

    @BeforeEach
    void setUp() {
        f = new IssueFixture(keysDir);
        doc = f.publish(IssueFixture.pdf(2));
        f.grant(doc, IssueFixture.READER);
        f.grant(doc, IssueFixture.READER_B);
        f.accounts.save(new Account(AUDITOR, EnumSet.of(Role.AUDITOR), new ConfidentialityLevel(1), true));
        verifier = new VerificationService(f.policy, f.registry, f.proofs, f.markSecrets, f.audit, f.clock);
    }

    // ------------------------------------------------------------------ producing copies in each state

    /** A copy whose record ends in {@code state}, produced the way it would happen for real. */
    private Copy copyIn(DistributionState state) {
        AtomicReference<byte[]> captured = new AtomicReference<>();
        Marker capturing = (original, request) -> {
            byte[] marked = Marker.pdfWatermarker().mark(original, request);
            captured.set(marked.clone());
            return marked;
        };
        switch (state) {
            case IN_PREPARATION -> {
                // The marked file leaks from the server, and the record can be neither advanced nor failed.
                f.registry.failUpdatesTo.addAll(EnumSet.of(DistributionState.PREPARED, DistributionState.FAILED));
                assertThrows(IssueFailedException.class, () -> f.service(capturing).issue(IssueFixture.READER, doc.documentId()));
            }
            case PREPARED -> {
                f.registry.failUpdatesTo.addAll(EnumSet.of(DistributionState.EMISSION_ATTEMPTED, DistributionState.FAILED));
                assertThrows(IssueFailedException.class, () -> f.service(capturing).issue(IssueFixture.READER, doc.documentId()));
            }
            case FAILED -> {
                f.registry.failUpdatesTo.add(DistributionState.PREPARED);
                assertThrows(IssueFailedException.class, () -> f.service(capturing).issue(IssueFixture.READER, doc.documentId()));
            }
            case EMISSION_ATTEMPTED -> f.service(capturing).issue(IssueFixture.READER, doc.documentId());
            case EMITTED -> {
                IssuedCopy copy = f.service(capturing).issue(IssueFixture.READER, doc.documentId());
                f.registry.failUpdatesTo.addAll(EnumSet.of(DistributionState.SERVER_COMPLETED, DistributionState.UNDETERMINED));
                deliver(copy);
            }
            case SERVER_COMPLETED -> deliver(f.service(capturing).issue(IssueFixture.READER, doc.documentId()));
            case UNDETERMINED -> f.service(capturing).issue(IssueFixture.READER, doc.documentId()).abandon();
        }
        f.registry.failUpdatesTo.clear();
        DistributionId id = f.registry.created.getLast();
        assertEquals(state, f.registry.stateOf(id), "setup");
        return new Copy(id, captured.get());
    }

    private record Copy(DistributionId id, byte[] bytes) {
    }

    private static byte[] deliver(IssuedCopy copy) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy.writeTo(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Same pages and text, different bytes: defeats the exact match, keeps the marks. */
    private static byte[] edited(byte[] pdf) {
        try (PDDocument d = Loader.loadPDF(pdf)) {
            d.getDocumentInformation().setTitle("edited by someone");
            return save(d);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] save(PDDocument d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.save(out);
        return out.toByteArray();
    }

    private void assertAuditedAlert(DistributionId id, AlertKind kind) {
        assertTrue(f.audit.readAll().stream().anyMatch(e -> e.type() == AuditEventType.INTEGRITY_ALERT
                && e.objectId().equals(id.value()) && kind.name().equals(e.detail())),
                "expected audited alert " + kind);
    }

    private static void assertNamesNobody(VerificationResult r) {
        assertFalse(r.toString().contains("reader-a"));
        assertFalse(r.toString().contains("reader-b"));
        assertEquals(VerificationResult.NOTICE, r.notice());
    }

    // ------------------------------------------------------------------ sent states: recognised

    @ParameterizedTest(name = "{0}: exact copy")
    @EnumSource(value = DistributionState.class, names = {"EMISSION_ATTEMPTED", "EMITTED", "SERVER_COMPLETED", "UNDETERMINED"})
    void anExactCopyOfASentDistributionIsRecognised(DistributionState state) {
        Copy copy = copyIn(state);

        VerificationResult r = verifier.verify(AUDITOR, copy.bytes());

        assertEquals(Verdict.EXACT_MATCH, r.verdict());
        assertEquals(1, r.matches().size());
        DistributionMatch m = r.matches().getFirst();
        assertEquals(copy.id(), m.distributionId());
        assertEquals(doc.documentId(), m.documentId());
        assertEquals(doc.versionId(), m.versionId());
        assertEquals(state, m.state());
        assertEquals(Evidence.EXACT_FINGERPRINT, m.evidence());
        assertEquals(MarkReading.SKIPPED, r.markReading());
        assertTrue(r.alerts().isEmpty());
        assertEquals(Fingerprints.sha256(copy.bytes()), r.suspectSha256());
        assertNamesNobody(r);
    }

    @ParameterizedTest(name = "{0}: edited copy")
    @EnumSource(value = DistributionState.class, names = {"EMISSION_ATTEMPTED", "EMITTED", "SERVER_COMPLETED", "UNDETERMINED"})
    void anEditedCopyOfASentDistributionIsRecognisedByItsMark(DistributionState state) {
        Copy copy = copyIn(state);

        VerificationResult r = verifier.verify(AUDITOR, edited(copy.bytes()));

        assertEquals(Verdict.MARK_MATCH, r.verdict());
        assertEquals(MarkReading.READ, r.markReading());
        DistributionMatch m = r.matches().getFirst();
        assertEquals(copy.id(), m.distributionId());
        assertEquals(Evidence.AUTHENTICATED_MARK, m.evidence());
        assertEquals(2, m.pagesWithMark());
        assertTrue(r.alerts().isEmpty());
        assertNamesNobody(r);
    }

    @Test
    void aCopyWithAPageRemovedIsStillRecognised() throws IOException {
        Copy copy = copyIn(DistributionState.SERVER_COMPLETED);
        byte[] onePage;
        try (PDDocument d = Loader.loadPDF(copy.bytes())) {
            d.removePage(1);
            onePage = save(d);
        }

        VerificationResult r = verifier.verify(AUDITOR, onePage);

        assertEquals(Verdict.MARK_MATCH, r.verdict());
        assertEquals(1, r.matches().getFirst().pagesWithMark());
    }

    // ------------------------------------------------------------------ unsent states: integrity alert

    @ParameterizedTest(name = "{0}: never sent")
    @EnumSource(value = DistributionState.class, names = {"IN_PREPARATION", "PREPARED", "FAILED"})
    void aCopyWhoseRecordNeverSentAByteRaisesAnAlert(DistributionState state) {
        Copy copy = copyIn(state);

        for (byte[] suspect : List.of(copy.bytes(), edited(copy.bytes()))) {
            VerificationResult r = verifier.verify(AUDITOR, suspect);

            assertEquals(Verdict.INCONCLUSIVE, r.verdict());
            assertTrue(r.matches().isEmpty());
            assertEquals(List.of(new IntegrityAlert(copy.id(), AlertKind.NEVER_SENT)), r.alerts());
        }
        assertAuditedAlert(copy.id(), AlertKind.NEVER_SENT);
    }

    // ------------------------------------------------------------------ records must be authentic

    @Test
    void aRecordWhoseHmacNoLongerMatchesIsExcluded() {
        Copy copy = copyIn(DistributionState.EMISSION_ATTEMPTED);
        // Someone with database access moves the record forward but cannot recompute its tag.
        AuthenticatedDistribution stored = f.registry.find(copy.id()).orElseThrow();
        DistributionRecord moved = stored.record().emitted(f.clock.instant());
        f.registry.update(DistributionState.EMISSION_ATTEMPTED, new AuthenticatedDistribution(moved, stored.tag()));

        VerificationResult exact = verifier.verify(AUDITOR, copy.bytes());
        VerificationResult byMark = verifier.verify(AUDITOR, edited(copy.bytes()));

        for (VerificationResult r : List.of(exact, byMark)) {
            assertEquals(Verdict.INCONCLUSIVE, r.verdict());
            assertEquals(List.of(new IntegrityAlert(copy.id(), AlertKind.RECORD_TAG_INVALID)), r.alerts());
        }
        assertAuditedAlert(copy.id(), AlertKind.RECORD_TAG_INVALID);
    }

    @Test
    void aRecordTaggedWithAnUnknownKeyIsExcluded() {
        Copy copy = copyIn(DistributionState.EMISSION_ATTEMPTED);
        AuthenticatedDistribution stored = f.registry.find(copy.id()).orElseThrow();
        DistributionRecord moved = stored.record().emitted(f.clock.instant());
        ProofTag relabelled = new ProofTag("retired-key", f.proofs.sign(moved).tag().mac());
        f.registry.update(DistributionState.EMISSION_ATTEMPTED, new AuthenticatedDistribution(moved, relabelled));

        VerificationResult r = verifier.verify(AUDITOR, copy.bytes());

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals(List.of(new IntegrityAlert(copy.id(), AlertKind.RECORD_KEY_UNKNOWN)), r.alerts());
    }

    // ------------------------------------------------------------------ forged and foreign marks

    @Test
    void aForgedMarkNamingARealDistributionRaisesAnAlertAndBlamesNoOne() {
        Copy real = copyIn(DistributionState.SERVER_COMPLETED);
        DistributionRecord record = f.registry.find(real.id()).orElseThrow().record();
        // The forger knows the id (it is printed on the copy) but not the key, so guesses a tag.
        byte[] forged = new PdfWatermarker().mark(IssueFixture.pdf(1), new MarkingRequest(real.id(),
                record.recipient(), record.issuedAt(), "0123456789abcdef0123456789abcdef", List.of(
                        new MarkPosition(0.1, 0.1), new MarkPosition(0.5, 0.5), new MarkPosition(0.9, 0.9))));

        VerificationResult r = verifier.verify(AUDITOR, forged);

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertTrue(r.matches().isEmpty());
        assertEquals(List.of(new IntegrityAlert(real.id(), AlertKind.FORGED_MARK)), r.alerts());
        assertAuditedAlert(real.id(), AlertKind.FORGED_MARK);
    }

    @Test
    void aMarkNamingNoKnownDistributionIsCountedButNotAttributed() {
        byte[] foreign = new PdfWatermarker().mark(IssueFixture.pdf(1), new MarkingRequest(DistributionId.random(),
                IssueFixture.READER, f.clock.instant(), "0123456789abcdef0123456789abcdef", List.of(
                        new MarkPosition(0.1, 0.1), new MarkPosition(0.5, 0.5), new MarkPosition(0.9, 0.9))));

        VerificationResult r = verifier.verify(AUDITOR, foreign);

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals(1, r.unmatchedMarks());
        assertTrue(r.alerts().isEmpty());
    }

    @Test
    void pagesCombinedFromTwoCopiesPointToBothDistributions() throws IOException {
        Copy a = copyIn(DistributionState.SERVER_COMPLETED);
        byte[] forB = deliver(f.service().issue(IssueFixture.READER_B, doc.documentId()));
        DistributionId b = f.registry.created.getLast();
        byte[] combined;
        try (PDDocument docA = Loader.loadPDF(a.bytes()); PDDocument docB = Loader.loadPDF(forB)) {
            docA.removePage(1);
            docA.importPage(docB.getPage(1));
            combined = save(docA);
        }

        VerificationResult r = verifier.verify(AUDITOR, combined);

        assertEquals(Verdict.MULTIPLE_DISTRIBUTIONS, r.verdict());
        assertEquals(List.of(a.id(), b), r.matches().stream().map(DistributionMatch::distributionId).toList());
        assertNamesNobody(r);
    }

    // ------------------------------------------------------------------ files without usable marks

    @Test
    void anUnrelatedPdfIsInconclusive() {
        VerificationResult r = verifier.verify(AUDITOR, IssueFixture.pdf(1));

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals(MarkReading.READ, r.markReading());
        assertTrue(r.matches().isEmpty() && r.alerts().isEmpty());
    }

    @Test
    void aFileThatIsNotAPdfIsCheckedByFingerprintOnly() {
        VerificationResult r = verifier.verify(AUDITOR, "plain text, not a pdf".getBytes());

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals(MarkReading.NOT_A_PDF, r.markReading());
    }

    @Test
    void anEncryptedPdfCannotBeAnalysed() throws IOException {
        byte[] encrypted;
        try (PDDocument d = Loader.loadPDF(copyIn(DistributionState.SERVER_COMPLETED).bytes())) {
            d.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
            encrypted = save(d);
        }

        VerificationResult r = verifier.verify(AUDITOR, encrypted);

        assertEquals(Verdict.INCONCLUSIVE, r.verdict());
        assertEquals(MarkReading.NOT_ANALYSABLE, r.markReading());
    }

    // ------------------------------------------------------------------ caller, input, audit

    @Test
    void onlyAnAuditorMayVerify() {
        Copy copy = copyIn(DistributionState.SERVER_COMPLETED);

        assertThrows(VerificationRefusedException.class, () -> verifier.verify(IssueFixture.READER, copy.bytes()));

        AuditEvent last = f.audit.last();
        assertEquals(AuditEventType.ACCESS_DENIED, last.type());
        assertEquals("ROLE_NOT_ALLOWED", last.detail());
        assertTrue(f.audit.readAll().stream().noneMatch(e -> e.type() == AuditEventType.VERIFICATION));
    }

    @Test
    void everyVerificationIsAuditedWithItsVerdict() {
        Copy copy = copyIn(DistributionState.SERVER_COMPLETED);

        VerificationResult r = verifier.verify(AUDITOR, copy.bytes());

        AuditEvent last = f.audit.last();
        assertEquals(AuditEventType.VERIFICATION, last.type());
        assertEquals(AuditOutcome.SUCCESS, last.outcome());
        assertEquals(r.verificationId(), last.objectId());
        assertEquals("EXACT_MATCH", last.detail());
        assertEquals(AUDITOR, last.actor());
    }

    @Test
    void noResultIsReturnedIfTheAuditCannotBeWritten() {
        Copy copy = copyIn(DistributionState.SERVER_COMPLETED);
        f.audit.failWhen = e -> e.type() == AuditEventType.VERIFICATION;

        assertThrows(VerificationFailedException.class, () -> verifier.verify(AUDITOR, copy.bytes()));
    }

    @Test
    void anAlertThatCannotBeAuditedMeansNoResult() {
        Copy copy = copyIn(DistributionState.FAILED);
        f.audit.failWhen = e -> e.type() == AuditEventType.INTEGRITY_ALERT;

        assertThrows(VerificationFailedException.class, () -> verifier.verify(AUDITOR, copy.bytes()));
    }

    @Test
    void refusesEmptyOrOversizedFilesAndAMissingCaller() {
        assertThrows(InvalidInputException.class, () -> verifier.verify(AUDITOR, new byte[0]));
        assertThrows(InvalidInputException.class, () -> verifier.verify(AUDITOR, null));
        assertThrows(InvalidInputException.class,
                () -> verifier.verify(AUDITOR, new byte[(int) PdfWatermarker.MAX_MARKED_BYTES + 1]));
        assertThrows(InvalidInputException.class, () -> verifier.verify(null, IssueFixture.pdf(1)));
    }
}
