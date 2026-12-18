package com.doctrace.api.issue;

import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Sha256Digest;
import com.doctrace.core.store.AuditLog;
import com.doctrace.core.store.DistributionRegistry;
import com.doctrace.core.store.EncryptedOriginalStore;
import com.doctrace.document.admission.PdfAdmission;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.document.admission.RejectionReason;
import com.doctrace.document.watermark.MarkPosition;
import com.doctrace.document.watermark.MarkVerifier;
import com.doctrace.document.watermark.MarkingException;
import com.doctrace.document.watermark.MarkingRequest;
import com.doctrace.security.access.AccessDecision;
import com.doctrace.security.access.AccessPolicy;
import com.doctrace.security.crypto.CryptoException;
import com.doctrace.security.crypto.DocumentCipher;
import com.doctrace.security.crypto.Fingerprints;
import com.doctrace.security.marking.DerivedMarks;
import com.doctrace.security.marking.MarkSecrets;
import com.doctrace.security.proof.DistributionProofs;
import java.time.Clock;
import java.util.List;

/**
 * Issues one marked copy of a document (BF-08, SR-13). Every check runs before any
 * document byte is returned; any failure stops the run (fail-closed).
 *
 * <ol>
 *   <li>Validate the caller (from the security context) and the document id.</li>
 *   <li>Access check: refused -> audit ACCESS_DENIED, {@link DocumentUnavailableException}, no record.</li>
 *   <li>Create and save the record in IN_PREPARATION.</li>
 *   <li>Decrypt the original (GCM tag checked).</li>
 *   <li>Compare its SHA-256 with the catalogue.</li>
 *   <li>Admit it again under the current policy; get its page count.</li>
 *   <li>Derive the watermark tag and positions (security module; no key leaves it).</li>
 *   <li>Watermark.</li>
 *   <li>Read the marks back from the output.</li>
 *   <li>SHA-256 of the copy.</li>
 *   <li>Save PREPARED with that fingerprint.</li>
 *   <li>Access check again: a revocation during marking stops delivery.</li>
 *   <li>Audit the distribution.</li>
 *   <li>Save EMISSION_ATTEMPTED and return the copy.</li>
 * </ol>
 * From step 3 on, a failure moves the record to FAILED with its reason and writes an
 * audit event. The quota gate (spec 5.6) is added in front of this service later.
 */
public final class IssueService {

    private final AccessPolicy policy;
    private final EncryptedOriginalStore originals;
    private final AuditLog auditLog;
    private final DocumentCipher cipher;
    private final MarkSecrets markSecrets;
    private final Marker marker;
    private final Clock clock;
    private final DistributionTracker tracker;

    public IssueService(AccessPolicy policy, EncryptedOriginalStore originals, DistributionRegistry registry,
            AuditLog auditLog, DocumentCipher cipher, DistributionProofs proofs, MarkSecrets markSecrets,
            Marker marker, Clock clock) {
        if (policy == null || originals == null || registry == null || auditLog == null || cipher == null
                || proofs == null || markSecrets == null || marker == null || clock == null) {
            throw new InvalidInputException("all collaborators are required");
        }
        this.policy = policy;
        this.originals = originals;
        this.auditLog = auditLog;
        this.cipher = cipher;
        this.markSecrets = markSecrets;
        this.marker = marker;
        this.clock = clock;
        this.tracker = new DistributionTracker(registry, proofs);
    }

    public IssuedCopy issue(UserId caller, DocumentId documentId) {
        // 1. Input
        if (caller == null || documentId == null) {
            throw new InvalidInputException("caller and documentId are required");
        }
        IssueAudit audit = new IssueAudit(auditLog, clock, caller, CorrelationId.random());

        // 2. First access check
        AccessDecision first = policy.decideDownload(caller, documentId);
        if (!first.allowed()) {
            DocumentUnavailableException refusal = new DocumentUnavailableException();
            audit.recordOnFailure(AuditEventType.ACCESS_DENIED, documentId.value(), AuditOutcome.DENIED,
                    first.reason().name(), refusal);
            throw refusal;
        }
        DocumentVersion document = first.document();

        // 3. Create the distribution
        Run run = new Run(audit);
        try {
            run.record = tracker.create(DistributionRecord.start(DistributionId.random(), document.documentId(),
                    document.versionId(), caller, clock.instant()));
        } catch (RuntimeException e) {
            IssueFailedException failure = new IssueFailedException(FailureReason.RECORD_PERSISTENCE_FAILED, null, e);
            audit.recordOnFailure(AuditEventType.PROCESSING_FAILURE, documentId.value(), AuditOutcome.FAILURE,
                    FailureReason.RECORD_PERSISTENCE_FAILED.name(), failure);
            throw failure;
        }

        // 4. Decrypt
        byte[] original;
        try {
            byte[] stored = originals.get(document.versionId())
                    .orElseThrow(() -> new CryptoException("No stored original"));
            original = cipher.decrypt(document.documentId(), document.versionId(), stored);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.ORIGINAL_DECRYPTION_FAILED, AuditEventType.INTEGRITY_ALERT, e);
        }

        // 5. Integrity of the original
        if (!Fingerprints.matches(original, document.originalSha256())) {
            throw run.fail(FailureReason.ORIGINAL_INTEGRITY_MISMATCH, AuditEventType.INTEGRITY_ALERT, null);
        }

        // 6. Admission under the current policy
        int pages;
        try {
            pages = PdfAdmission.admit(original).pageCount();
        } catch (PdfRejectedException e) {
            throw run.fail(reasonFor(e.reason()), AuditEventType.PROCESSING_FAILURE, e);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.ORIGINAL_NOT_ADMISSIBLE, AuditEventType.PROCESSING_FAILURE, e);
        }

        // 7. Marking values, derived in the security module
        MarkingRequest request;
        try {
            DerivedMarks marks = markSecrets.derive(run.record);
            List<MarkPosition> positions = marks.positions().stream()
                    .map(p -> new MarkPosition(p.x(), p.y()))
                    .toList();
            request = new MarkingRequest(run.record.distributionId(), caller, run.record.issuedAt(),
                    marks.tagHex(), positions);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.MARKING_FAILED, AuditEventType.MARKING_FAILURE, e);
        }

        // 8. Watermark
        byte[] copy;
        try {
            copy = marker.mark(original, request);
        } catch (PdfRejectedException e) {
            throw run.fail(reasonFor(e.reason()), AuditEventType.PROCESSING_FAILURE, e);
        } catch (MarkingException e) {
            throw run.fail(e.reason(), AuditEventType.MARKING_FAILURE, e);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.MARKING_FAILED, AuditEventType.MARKING_FAILURE, e);
        }

        // 9. Read the marks back
        try {
            MarkVerifier.verify(copy, request, pages);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.MARK_VERIFICATION_FAILED, AuditEventType.MARKING_FAILURE, e);
        }

        // 10. Fingerprint of the copy
        Sha256Digest finalSha256;
        try {
            finalSha256 = Fingerprints.sha256(copy);
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.FINGERPRINT_FAILED, AuditEventType.PROCESSING_FAILURE, e);
        }

        // 11. PREPARED
        try {
            run.record = tracker.advance(run.record, run.record.prepared(finalSha256, clock.instant()));
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.RECORD_PERSISTENCE_FAILED, AuditEventType.PROCESSING_FAILURE, e);
        }

        // 12. Second access check, read afresh
        AccessDecision second = null;
        RuntimeException checkError = null;
        try {
            second = policy.decideDownload(caller, documentId);
        } catch (RuntimeException e) {
            checkError = e;
        }
        if (second == null || !second.allowed() || !document.equals(second.document())) {
            // A check that could not run counts as a refusal.
            DocumentUnavailableException refusal = new DocumentUnavailableException();
            if (checkError != null) {
                refusal.addSuppressed(checkError);
            }
            run.failRefused(refusal);
            throw refusal;
        }

        // 13. Audit the distribution: it must be recorded before any byte leaves
        try {
            audit.record(AuditEventType.DISTRIBUTION, run.record.distributionId().value(),
                    AuditOutcome.SUCCESS, "READY_FOR_DELIVERY");
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.RECORD_PERSISTENCE_FAILED, AuditEventType.PROCESSING_FAILURE, e);
        }

        // 14. EMISSION_ATTEMPTED
        try {
            run.record = tracker.advance(run.record, run.record.emissionAttempted(clock.instant()));
        } catch (RuntimeException e) {
            throw run.fail(FailureReason.RECORD_PERSISTENCE_FAILED, AuditEventType.PROCESSING_FAILURE, e);
        }
        return new IssuedCopy(copy, run.record, tracker, audit, clock);
    }

    /** Maps an admission refusal to the distribution failure code. */
    static FailureReason reasonFor(RejectionReason reason) {
        return switch (reason) {
            case STEGANOGRAPHY_NOT_IMPLEMENTED -> FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED;
            case TOO_LARGE, TOO_MANY_PAGES, TOO_COMPLEX, IMAGE_TOO_LARGE -> FailureReason.PROCESSING_LIMIT_EXCEEDED;
            case EMPTY, NOT_A_PDF, MALFORMED, ENCRYPTED, NO_PAGES, ACTIVE_CONTENT, EMBEDDED_FILE ->
                    FailureReason.ORIGINAL_NOT_ADMISSIBLE;
        };
    }

    /** State of one run after its record exists. */
    private final class Run {

        private final IssueAudit audit;
        private DistributionRecord record;

        Run(IssueAudit audit) {
            this.audit = audit;
        }

        /** Moves the record to FAILED, audits, and returns the exception to throw. */
        IssueFailedException fail(FailureReason reason, AuditEventType type, Throwable cause) {
            IssueFailedException failure = new IssueFailedException(reason, record.distributionId(), cause);
            tracker.tryFail(record, reason, clock.instant(), failure).ifPresent(r -> record = r);
            audit.recordOnFailure(type, record.distributionId().value(), AuditOutcome.FAILURE, reason.name(), failure);
            return failure;
        }

        /** Access was withdrawn before delivery: FAILED, audited as a refusal. */
        void failRefused(DocumentUnavailableException refusal) {
            FailureReason reason = FailureReason.ACCESS_REVOKED_BEFORE_DELIVERY;
            tracker.tryFail(record, reason, clock.instant(), refusal).ifPresent(r -> record = r);
            audit.recordOnFailure(AuditEventType.ACCESS_DENIED, record.distributionId().value(),
                    AuditOutcome.DENIED, reason.name(), refusal);
        }
    }
}
