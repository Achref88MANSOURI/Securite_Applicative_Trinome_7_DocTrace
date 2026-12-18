package com.doctrace.api.publish;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.DocumentFormat;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.store.AuditLog;
import com.doctrace.core.store.DocumentCatalog;
import com.doctrace.core.store.EncryptedOriginalStore;
import com.doctrace.document.admission.AdmittedPdf;
import com.doctrace.document.admission.PdfAdmission;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.security.access.AccessDecision;
import com.doctrace.security.access.AccessPolicy;
import com.doctrace.security.crypto.DocumentCipher;
import com.doctrace.security.crypto.Fingerprints;
import java.time.Clock;

/**
 * Publishes a PDF (BF-04, scenario S1, spec figure 2):
 * <ol>
 *   <li>Caller: active PUBLISHER, else audit ACCESS_DENIED and refuse.</li>
 *   <li>Classification: a valid level.</li>
 *   <li>Admission: size, header, structure, active content, images.</li>
 *   <li>Antivirus: only CLEAN passes; UNAVAILABLE refuses the file too.</li>
 *   <li>SHA-256 of the original, before encryption (SR-10).</li>
 *   <li>Encrypt with its own data key and store (SR-07).</li>
 *   <li>Audit the publication, then add it to the catalogue: a document becomes visible only once audited.</li>
 * </ol>
 * The grants (ACL) are set afterwards by the owner; until then nobody can download it.
 */
public final class PublicationService {

    /** A published document and its page count. */
    public record Published(DocumentVersion version, int pages) {
    }

    private final AccessPolicy policy;
    private final MalwareScanner scanner;
    private final DocumentCipher cipher;
    private final EncryptedOriginalStore originals;
    private final DocumentCatalog catalog;
    private final AuditLog auditLog;
    private final Clock clock;

    public PublicationService(AccessPolicy policy, MalwareScanner scanner, DocumentCipher cipher,
            EncryptedOriginalStore originals, DocumentCatalog catalog, AuditLog auditLog, Clock clock) {
        if (policy == null || scanner == null || cipher == null || originals == null || catalog == null
                || auditLog == null || clock == null) {
            throw new InvalidInputException("all collaborators are required");
        }
        this.policy = policy;
        this.scanner = scanner;
        this.cipher = cipher;
        this.originals = originals;
        this.catalog = catalog;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    public Published publish(UserId caller, byte[] pdf, int classificationRank) {
        if (caller == null || pdf == null) {
            throw new InvalidInputException("caller and file are required");
        }
        CorrelationId correlationId = CorrelationId.random();
        DocumentId documentId = DocumentId.random();

        // 1. Caller
        AccessDecision decision = policy.decidePublication(caller);
        if (!decision.allowed()) {
            PublicationRefusedException refusal = new PublicationRefusedException();
            auditQuietly(AuditEventType.ACCESS_DENIED, caller, documentId, AuditOutcome.DENIED, correlationId,
                    decision.reason().name(), refusal);
            throw refusal;
        }

        // 2. Classification
        ConfidentialityLevel classification = new ConfidentialityLevel(classificationRank);

        // 3. Admission
        AdmittedPdf admitted;
        try {
            admitted = PdfAdmission.admit(pdf);
        } catch (PdfRejectedException e) {
            FileRejectedException rejected = new FileRejectedException(e.reason().name(), e);
            auditQuietly(AuditEventType.PUBLICATION, caller, documentId, AuditOutcome.FAILURE, correlationId,
                    e.reason().name(), rejected);
            throw rejected;
        }

        // 4. Antivirus
        ScanResult scan;
        try {
            scan = scanner.scan(pdf);
        } catch (RuntimeException e) {
            scan = ScanResult.UNAVAILABLE;
        }
        if (scan == ScanResult.INFECTED) {
            FileRejectedException rejected = new FileRejectedException("MALWARE_DETECTED", null);
            auditQuietly(AuditEventType.PUBLICATION, caller, documentId, AuditOutcome.FAILURE, correlationId,
                    "MALWARE_DETECTED", rejected);
            throw rejected;
        }
        if (scan != ScanResult.CLEAN) {
            ScannerUnavailableException unavailable = new ScannerUnavailableException();
            auditQuietly(AuditEventType.PUBLICATION, caller, documentId, AuditOutcome.FAILURE, correlationId,
                    "MALWARE_SCAN_UNAVAILABLE", unavailable);
            throw unavailable;
        }

        // 5. Fingerprint, 6. encrypt and store
        VersionId versionId = VersionId.random();
        DocumentVersion version = new DocumentVersion(documentId, versionId, caller, DocumentFormat.PDF, pdf.length,
                Fingerprints.sha256(pdf), classification, clock.instant());
        originals.put(versionId, cipher.encrypt(documentId, versionId, pdf));

        // 7. Audit, then make it visible
        auditLog.append(AuditEvent.of(clock.instant(), AuditEventType.PUBLICATION, caller, documentId.value(),
                AuditOutcome.SUCCESS, correlationId, scanner.skipsScanning() ? "SCAN_SKIPPED_DEV" : null));
        catalog.add(version);
        return new Published(version, admitted.pageCount());
    }

    private void auditQuietly(AuditEventType type, UserId actor, DocumentId documentId, AuditOutcome outcome,
            CorrelationId correlationId, String detail, RuntimeException failure) {
        try {
            auditLog.append(AuditEvent.of(clock.instant(), type, actor, documentId.value(), outcome, correlationId,
                    detail));
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
        }
    }
}
