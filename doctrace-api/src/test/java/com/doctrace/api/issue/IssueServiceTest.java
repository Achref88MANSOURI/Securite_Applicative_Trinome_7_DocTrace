package com.doctrace.api.issue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Role;
import com.doctrace.document.watermark.FoundMark;
import com.doctrace.document.watermark.MarkReader;
import com.doctrace.document.watermark.MarkVerifier;
import com.doctrace.document.watermark.MarkingException;
import com.doctrace.document.watermark.PageMarks;
import com.doctrace.security.crypto.Fingerprints;
import com.doctrace.security.proof.ProofCheck;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SR-13 verification criteria: two downloads get different identifiers; refused access,
 * an altered original, a marking failure, a fingerprint or record failure all stop the
 * run with no document byte returned and no state "emitted".
 */
class IssueServiceTest {

    @TempDir
    Path keysDir;

    private IssueFixture f;
    private DocumentVersion doc;

    @BeforeEach
    void setUp() {
        f = new IssueFixture(keysDir);
        doc = f.publish(IssueFixture.pdf(2));
        f.grant(doc, IssueFixture.READER);
    }

    private static byte[] deliver(IssuedCopy copy) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy.writeTo(out);
        return out.toByteArray();
    }

    private IssueFailedException assertIssueFails(FailureReason expected, IssueService service) {
        IssueFailedException e = assertThrows(IssueFailedException.class,
                () -> service.issue(IssueFixture.READER, doc.documentId()));
        assertEquals(expected, e.reason());
        return e;
    }

    /** The record exists, is FAILED with this reason, and never reached a state that may have sent bytes. */
    private void assertFailedRecord(DistributionId id, FailureReason reason) {
        DistributionRecord r = f.registry.find(id).orElseThrow().record();
        assertEquals(DistributionState.FAILED, r.state());
        assertEquals(reason, r.failureReason());
        assertTrue(f.registry.history.stream()
                .filter(d -> d.record().distributionId().equals(id))
                .noneMatch(d -> d.record().state().mayHaveSentBytes()), "no state that may have sent bytes");
    }

    private void assertAudited(AuditEventType type, AuditOutcome outcome, String detail) {
        assertTrue(f.audit.readAll().stream().anyMatch(e -> e.type() == type && e.outcome() == outcome
                && detail.equals(e.detail())), "expected audit " + type + "/" + outcome + "/" + detail);
    }

    private void assertEveryRecordVersionIsAuthenticAndInMilliseconds() {
        assertTrue(f.registry.history.size() > 0);
        for (AuthenticatedDistribution d : f.registry.history) {
            assertEquals(ProofCheck.VALID, f.proofs.check(d), "tag of " + d.record().state());
            assertEquals(0, d.record().issuedAt().getNano() % 1_000_000);
            assertEquals(0, d.record().stateChangedAt().getNano() % 1_000_000);
        }
        for (AuditEvent e : f.audit.readAll()) {
            assertEquals(0, e.occurredAt().getNano() % 1_000_000);
        }
    }

    // ------------------------------------------------------------------ success

    @Test
    void issuesAMarkedCopyAndRecordsEveryStep() throws IOException {
        IssuedCopy copy = f.service().issue(IssueFixture.READER, doc.documentId());

        assertEquals(DistributionState.EMISSION_ATTEMPTED, copy.state());
        assertEquals("application/pdf", copy.mediaType());

        byte[] bytes = deliver(copy);

        assertEquals(DistributionState.SERVER_COMPLETED, copy.state());
        assertEquals(DistributionState.SERVER_COMPLETED, f.registry.stateOf(copy.distributionId()));
        assertEquals(copy.size(), bytes.length);
        assertEquals(copy.sha256(), Fingerprints.sha256(bytes), "the record holds the fingerprint of the sent bytes");

        List<DistributionState> states = f.registry.history.stream().map(d -> d.record().state()).toList();
        assertEquals(List.of(DistributionState.IN_PREPARATION, DistributionState.PREPARED,
                DistributionState.EMISSION_ATTEMPTED, DistributionState.EMITTED,
                DistributionState.SERVER_COMPLETED), states);
        assertEveryRecordVersionIsAuthenticAndInMilliseconds();
        assertAudited(AuditEventType.DISTRIBUTION, AuditOutcome.SUCCESS, "READY_FOR_DELIVERY");
    }

    @Test
    void theCopyCarriesMarksWhoseTagOnlyTheKeyCouldProduce() throws IOException {
        IssuedCopy copy = f.service().issue(IssueFixture.READER, doc.documentId());
        byte[] bytes = deliver(copy);
        DistributionRecord record = f.registry.find(copy.distributionId()).orElseThrow().record();

        List<PageMarks> pages = MarkReader.read(bytes);
        assertEquals(2, pages.size());
        for (PageMarks page : pages) {
            assertEquals(3, page.discreetMarks().size());
            FoundMark mark = page.discreetMarks().getFirst();
            assertEquals(copy.distributionId(), mark.distributionId());
            assertTrue(f.markSecrets.tagMatches(record, f.keys.currentMacKeyId(), mark.tagHex()));
            assertTrue(page.visibleLines().getFirst().contains("reader-a"));
        }
    }

    @Test
    void timestampsAreRoundedToTheMillisecond() {
        IssuedCopy copy = f.service().issue(IssueFixture.READER, doc.documentId());
        DistributionRecord r = f.registry.find(copy.distributionId()).orElseThrow().record();

        // The test clock always has sub-millisecond digits.
        assertEquals(0, r.issuedAt().getNano() % 1_000_000);
        assertTrue(f.clock.instant().getNano() % 1_000_000 != 0);
        assertEveryRecordVersionIsAuthenticAndInMilliseconds();
    }

    @Test
    void twoDownloadsOfTheSameVersionGetDifferentIdsAndFingerprints() throws IOException {
        IssueService service = f.service();
        IssuedCopy first = service.issue(IssueFixture.READER, doc.documentId());
        IssuedCopy second = service.issue(IssueFixture.READER, doc.documentId());

        assertNotEquals(first.distributionId(), second.distributionId());
        assertNotEquals(first.sha256(), second.sha256());
        byte[] a = deliver(first);
        byte[] b = deliver(second);
        assertEquals(first.sha256(), Fingerprints.sha256(a));
        assertEquals(second.sha256(), Fingerprints.sha256(b));
    }

    @Test
    void twoRecipientsGetCopiesThatOnlyPassTheirOwnCheck() throws IOException {
        f.grant(doc, IssueFixture.READER_B);
        IssueService service = f.service();

        byte[] forA = deliver(service.issue(IssueFixture.READER, doc.documentId()));
        byte[] forB = deliver(service.issue(IssueFixture.READER_B, doc.documentId()));

        assertTrue(MarkReader.read(forA).getFirst().visibleLines().getFirst().contains("reader-a"));
        assertTrue(MarkReader.read(forB).getFirst().visibleLines().getFirst().contains("reader-b"));
    }

    // ------------------------------------------------------------------ refused access (no record)

    @Test
    void refusedAccessCreatesNoRecordAndLooksLikeAMissingDocument() {
        IssueService service = f.service();

        DocumentUnavailableException forbidden = assertThrows(DocumentUnavailableException.class,
                () -> service.issue(IssueFixture.READER_B, doc.documentId()));
        DocumentUnavailableException missing = assertThrows(DocumentUnavailableException.class,
                () -> service.issue(IssueFixture.READER, DocumentId.random()));

        assertEquals(forbidden.getMessage(), missing.getMessage());
        assertTrue(f.registry.created.isEmpty());
        assertAudited(AuditEventType.ACCESS_DENIED, AuditOutcome.DENIED, "NO_ACTIVE_GRANT");
        assertAudited(AuditEventType.ACCESS_DENIED, AuditOutcome.DENIED, "UNKNOWN_DOCUMENT");
    }

    @Test
    void adminAndAuditorAreRefusedEvenWithAGrant() {
        for (Role role : new Role[] {Role.ADMIN, Role.AUDITOR}) {
            var user = new com.doctrace.core.id.UserId("user-" + role.name().toLowerCase());
            f.accounts.save(new Account(user, EnumSet.of(role), new ConfidentialityLevel(9), true));
            f.grant(doc, user);

            assertThrows(DocumentUnavailableException.class, () -> f.service().issue(user, doc.documentId()));
        }
        assertTrue(f.registry.created.isEmpty());
        assertAudited(AuditEventType.ACCESS_DENIED, AuditOutcome.DENIED, "ROLE_NOT_ALLOWED");
    }

    @Test
    void insufficientClearanceIsRefused() {
        f.accounts.save(new Account(IssueFixture.READER, EnumSet.of(Role.READER), new ConfidentialityLevel(1), true));

        assertThrows(DocumentUnavailableException.class, () -> f.service().issue(IssueFixture.READER, doc.documentId()));
        assertAudited(AuditEventType.ACCESS_DENIED, AuditOutcome.DENIED, "CLEARANCE_TOO_LOW");
    }

    // ------------------------------------------------------------------ failures after access (FAILED record)

    @Test
    void anAlteredCiphertextStopsTheRun() {
        f.originals.flipByte(doc.versionId(), 200);

        IssueFailedException e = assertIssueFails(FailureReason.ORIGINAL_DECRYPTION_FAILED, f.service());

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.ORIGINAL_DECRYPTION_FAILED);
        assertAudited(AuditEventType.INTEGRITY_ALERT, AuditOutcome.FAILURE, "ORIGINAL_DECRYPTION_FAILED");
    }

    @Test
    void aMissingStoredOriginalStopsTheRun() {
        f.originals.remove(doc.versionId());

        assertIssueFails(FailureReason.ORIGINAL_DECRYPTION_FAILED, f.service());
    }

    @Test
    void aReplacedOriginalWithAValidEncryptionButAnotherFingerprintStopsTheRun() {
        // An attacker who can encrypt (but not change the catalogue) swaps in another PDF.
        f.originals.put(doc.versionId(), f.cipher.encrypt(doc.documentId(), doc.versionId(), IssueFixture.pdf(1)));

        IssueFailedException e = assertIssueFails(FailureReason.ORIGINAL_INTEGRITY_MISMATCH, f.service());

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.ORIGINAL_INTEGRITY_MISMATCH);
        assertAudited(AuditEventType.INTEGRITY_ALERT, AuditOutcome.FAILURE, "ORIGINAL_INTEGRITY_MISMATCH");
    }

    @Test
    void anOriginalWithAnEligiblePngIsRefusedWithAClearReason() {
        DocumentVersion withPng = f.publish(IssueFixture.pdf(1, true));
        f.grant(withPng, IssueFixture.READER);

        IssueFailedException e = assertThrows(IssueFailedException.class,
                () -> f.service().issue(IssueFixture.READER, withPng.documentId()));

        assertEquals(FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED, e.reason());
        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED);
        assertAudited(AuditEventType.PROCESSING_FAILURE, AuditOutcome.FAILURE, "STEGANOGRAPHY_NOT_IMPLEMENTED");
    }

    @Test
    void aMarkingFailureStopsTheRun() {
        Marker broken = (original, request) -> {
            throw new MarkingException(FailureReason.MARKING_FAILED);
        };

        IssueFailedException e = assertIssueFails(FailureReason.MARKING_FAILED, f.service(broken));

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.MARKING_FAILED);
        assertAudited(AuditEventType.MARKING_FAILURE, AuditOutcome.FAILURE, "MARKING_FAILED");
    }

    @Test
    void anUnexpectedErrorInTheMarkerStopsTheRun() {
        Marker crashing = (original, request) -> {
            throw new IllegalStateException("parser crashed");
        };

        assertIssueFails(FailureReason.MARKING_FAILED, f.service(crashing));
    }

    @Test
    void aMarkerThatReturnsTheUnmarkedOriginalIsCaughtByTheReadBack() {
        Marker lazy = (original, request) -> original;

        IssueFailedException e = assertIssueFails(FailureReason.MARK_VERIFICATION_FAILED, f.service(lazy));

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.MARK_VERIFICATION_FAILED);
    }

    @Test
    void aMarkerThatMarksForSomeoneElseIsCaughtByTheReadBack() {
        Marker wrong = (original, request) -> Marker.pdfWatermarker().mark(original,
                new com.doctrace.document.watermark.MarkingRequest(DistributionId.random(), request.recipient(),
                        request.issuedAt(), request.tagHex(), request.positions()));

        assertIssueFails(FailureReason.MARK_VERIFICATION_FAILED, f.service(wrong));
    }

    @Test
    void aFailureToSavePreparedStopsTheRun() {
        f.registry.failUpdatesTo.add(DistributionState.PREPARED);

        IssueFailedException e = assertIssueFails(FailureReason.RECORD_PERSISTENCE_FAILED, f.service());

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.RECORD_PERSISTENCE_FAILED);
    }

    @Test
    void aFailureToCreateTheRecordStopsTheRunBeforeAnyWork() {
        f.registry.failCreate = true;
        Marker mustNotRun = (original, request) -> {
            throw new AssertionError("marking must not start without a record");
        };

        IssueFailedException e = assertIssueFails(FailureReason.RECORD_PERSISTENCE_FAILED, f.service(mustNotRun));

        assertTrue(e.distributionId().isEmpty());
        assertAudited(AuditEventType.PROCESSING_FAILURE, AuditOutcome.FAILURE, "RECORD_PERSISTENCE_FAILED");
    }

    @Test
    void aRevocationDuringMarkingStopsDelivery() {
        var grant = f.grants.find(doc.documentId(), IssueFixture.READER).getFirst();
        Marker revokingWhileMarking = (original, request) -> {
            f.grants.revoke(grant.grantId(), f.clock.instant());
            return Marker.pdfWatermarker().mark(original, request);
        };

        assertThrows(DocumentUnavailableException.class,
                () -> f.service(revokingWhileMarking).issue(IssueFixture.READER, doc.documentId()));

        DistributionId id = f.registry.created.getFirst();
        assertFailedRecord(id, FailureReason.ACCESS_REVOKED_BEFORE_DELIVERY);
        assertAudited(AuditEventType.ACCESS_DENIED, AuditOutcome.DENIED, "ACCESS_REVOKED_BEFORE_DELIVERY");
    }

    @Test
    void anAccountDeactivatedDuringMarkingStopsDelivery() {
        Marker deactivating = (original, request) -> {
            f.accounts.save(new Account(IssueFixture.READER, EnumSet.of(Role.READER), new ConfidentialityLevel(2), false));
            return Marker.pdfWatermarker().mark(original, request);
        };

        assertThrows(DocumentUnavailableException.class,
                () -> f.service(deactivating).issue(IssueFixture.READER, doc.documentId()));
        assertFailedRecord(f.registry.created.getFirst(), FailureReason.ACCESS_REVOKED_BEFORE_DELIVERY);
    }

    @Test
    void aFailureToAuditTheDistributionStopsDelivery() {
        f.audit.failWhen = e -> e.type() == AuditEventType.DISTRIBUTION;

        IssueFailedException e = assertIssueFails(FailureReason.RECORD_PERSISTENCE_FAILED, f.service());

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.RECORD_PERSISTENCE_FAILED);
    }

    @Test
    void aFailureToSaveEmissionAttemptedStopsDelivery() {
        f.registry.failUpdatesTo.add(DistributionState.EMISSION_ATTEMPTED);

        IssueFailedException e = assertIssueFails(FailureReason.RECORD_PERSISTENCE_FAILED, f.service());

        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.RECORD_PERSISTENCE_FAILED);
    }

    @Test
    void aFailureIsStillReportedWhenTheAuditLogIsDownToo() {
        f.originals.flipByte(doc.versionId(), 200);
        f.audit.failWhen = e -> true;

        IssueFailedException e = assertIssueFails(FailureReason.ORIGINAL_DECRYPTION_FAILED, f.service());

        assertEquals(1, e.getSuppressed().length, "the audit error is kept with the failure");
        assertFailedRecord(e.distributionId().orElseThrow(), FailureReason.ORIGINAL_DECRYPTION_FAILED);
    }

    @Test
    void everyFailedRecordIsStillAuthentic() {
        f.originals.flipByte(doc.versionId(), 200);
        assertIssueFails(FailureReason.ORIGINAL_DECRYPTION_FAILED, f.service());

        assertEveryRecordVersionIsAuthenticAndInMilliseconds();
    }

    @Test
    void refusesMissingArguments() {
        IssueService service = f.service();

        assertThrows(com.doctrace.core.error.InvalidInputException.class, () -> service.issue(null, doc.documentId()));
        assertThrows(com.doctrace.core.error.InvalidInputException.class, () -> service.issue(IssueFixture.READER, null));
    }

    @Test
    void theSentCopyIsTheVerifiedOne() throws IOException {
        IssuedCopy copy = f.service().issue(IssueFixture.READER, doc.documentId());
        byte[] bytes = deliver(copy);

        // Independent re-check of what actually left the service.
        DistributionRecord r = f.registry.find(copy.distributionId()).orElseThrow().record();
        var marks = f.markSecrets.derive(r);
        MarkVerifier.verify(bytes, new com.doctrace.document.watermark.MarkingRequest(r.distributionId(),
                r.recipient(), r.issuedAt(), marks.tagHex(), marks.positions().stream()
                        .map(p -> new com.doctrace.document.watermark.MarkPosition(p.x(), p.y())).toList()), 2);
    }
}
