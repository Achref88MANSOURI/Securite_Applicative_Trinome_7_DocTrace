package com.doctrace.api.verify;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Sha256Digest;
import com.doctrace.core.store.AuditLog;
import com.doctrace.core.store.DistributionRegistry;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.document.watermark.FoundMark;
import com.doctrace.document.watermark.MarkReader;
import com.doctrace.document.watermark.PageMarks;
import com.doctrace.document.watermark.PdfWatermarker;
import com.doctrace.security.access.AccessDecision;
import com.doctrace.security.access.AccessPolicy;
import com.doctrace.security.crypto.Fingerprints;
import com.doctrace.security.keys.KeyUnavailableException;
import com.doctrace.security.marking.MarkSecrets;
import com.doctrace.security.proof.DistributionProofs;
import com.doctrace.security.proof.ProofCheck;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Checks a suspect file against the distributions DocTrace recorded (BF-11, spec 2.8.3).
 *
 * <ol>
 *   <li>Validate the caller and the file size.</li>
 *   <li>Caller check: active AUDITOR, else audit ACCESS_DENIED and refuse.</li>
 *   <li>New verification id; SHA-256 of the file.</li>
 *   <li>Exact match on the recorded final fingerprints.</li>
 *   <li>If found, skip the marks.</li>
 *   <li>Otherwise read the discreet marks (PDF only; nothing in the file is run).</li>
 *   <li>Check each distinct mark against its record and the key.</li>
 *   <li>Decide the verdict.</li>
 *   <li>Audit every alert, then the verification; any audit failure means no result.</li>
 *   <li>Return the result, which names distributions, never people.</li>
 * </ol>
 * A record counts only if its HMAC is valid. A record in a state that may have sent bytes
 * (EMISSION_ATTEMPTED, EMITTED, SERVER_COMPLETED, UNDETERMINED) can be matched; one in
 * IN_PREPARATION, PREPARED or FAILED never sent a byte, so finding it raises an alert.
 */
public final class VerificationService {

    private final AccessPolicy policy;
    private final DistributionRegistry registry;
    private final DistributionProofs proofs;
    private final MarkSecrets markSecrets;
    private final AuditLog auditLog;
    private final Clock clock;

    public VerificationService(AccessPolicy policy, DistributionRegistry registry, DistributionProofs proofs,
            MarkSecrets markSecrets, AuditLog auditLog, Clock clock) {
        if (policy == null || registry == null || proofs == null || markSecrets == null || auditLog == null
                || clock == null) {
            throw new InvalidInputException("all collaborators are required");
        }
        this.policy = policy;
        this.registry = registry;
        this.proofs = proofs;
        this.markSecrets = markSecrets;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    public VerificationResult verify(UserId caller, byte[] suspect) {
        // 1. Input
        if (caller == null) {
            throw new InvalidInputException("caller is required");
        }
        if (suspect == null || suspect.length == 0 || suspect.length > PdfWatermarker.MAX_MARKED_BYTES) {
            throw new InvalidInputException("the file must be between 1 and "
                    + PdfWatermarker.MAX_MARKED_BYTES + " bytes");
        }
        CorrelationId correlationId = CorrelationId.random();
        UUID verificationId = UUID.randomUUID();

        // 2. Caller
        AccessDecision decision = policy.decideVerification(caller);
        if (!decision.allowed()) {
            VerificationRefusedException refusal = new VerificationRefusedException();
            try {
                audit(AuditEventType.ACCESS_DENIED, caller, verificationId, AuditOutcome.DENIED, correlationId,
                        decision.reason().name());
            } catch (RuntimeException e) {
                refusal.addSuppressed(e);
            }
            throw refusal;
        }

        try {
            // 3. Fingerprint
            Sha256Digest sha256 = Fingerprints.sha256(suspect);
            List<DistributionMatch> matches = new ArrayList<>();
            List<IntegrityAlert> alerts = new ArrayList<>();

            // 4. Exact match
            for (AuthenticatedDistribution candidate : registry.findByFinalSha256(sha256)) {
                DistributionRecord record = candidate.record();
                if (acceptRecord(candidate, alerts) && acceptState(record, alerts)) {
                    matches.add(match(record, Evidence.EXACT_FINGERPRINT, 0));
                }
            }

            // 5 - 7. Marks, only when there is no exact match
            MarkReading reading = MarkReading.SKIPPED;
            int unmatched = 0;
            if (matches.isEmpty()) {
                Optional<List<PageMarks>> pages = Optional.empty();
                if (!isPdf(suspect)) {
                    reading = MarkReading.NOT_A_PDF;
                } else {
                    try {
                        pages = Optional.of(MarkReader.read(suspect));
                        reading = MarkReading.READ;
                    } catch (PdfRejectedException e) {
                        reading = MarkReading.NOT_ANALYSABLE;
                    }
                }
                for (Map.Entry<FoundMark, Integer> mark : distinctMarks(pages.orElse(List.of())).entrySet()) {
                    Optional<AuthenticatedDistribution> found = registry.find(mark.getKey().distributionId());
                    if (found.isEmpty()) {
                        unmatched++;
                        continue;
                    }
                    if (acceptRecord(found.get(), alerts) && acceptTag(found.get(), mark.getKey(), alerts)
                            && acceptState(found.get().record(), alerts)) {
                        matches.add(match(found.get().record(), Evidence.AUTHENTICATED_MARK, mark.getValue()));
                    }
                }
            }

            // 8. Verdict
            Verdict verdict = verdict(matches);

            // 9. Audit: alerts first (once each, even if found by both fingerprint and mark), then the verification
            List<IntegrityAlert> distinctAlerts = alerts.stream().distinct().toList();
            for (IntegrityAlert alert : distinctAlerts) {
                audit(AuditEventType.INTEGRITY_ALERT, caller, alert.distributionId().value(), AuditOutcome.FAILURE,
                        correlationId, alert.kind().name());
            }
            audit(AuditEventType.VERIFICATION, caller, verificationId, AuditOutcome.SUCCESS, correlationId,
                    verdict.name());

            // 10. Result
            return new VerificationResult(verificationId, sha256, verdict, matches, distinctAlerts, reading, unmatched);
        } catch (RuntimeException e) {
            // Registry or audit failure: fail closed, no partial result.
            throw new VerificationFailedException(e);
        }
    }

    /** Step 4a / 7b: only a record whose HMAC is valid counts. */
    private boolean acceptRecord(AuthenticatedDistribution candidate, List<IntegrityAlert> alerts) {
        ProofCheck check = proofs.check(candidate);
        if (check == ProofCheck.VALID) {
            return true;
        }
        AlertKind kind = check == ProofCheck.UNKNOWN_KEY ? AlertKind.RECORD_KEY_UNKNOWN : AlertKind.RECORD_TAG_INVALID;
        alerts.add(new IntegrityAlert(candidate.record().distributionId(), kind));
        return false;
    }

    /** Step 7c: the tag in the mark must be the one the key gives for this record. */
    private boolean acceptTag(AuthenticatedDistribution candidate, FoundMark mark, List<IntegrityAlert> alerts) {
        boolean authentic;
        try {
            authentic = markSecrets.tagMatches(candidate.record(), candidate.tag().keyId(), mark.tagHex());
        } catch (KeyUnavailableException e) {
            alerts.add(new IntegrityAlert(candidate.record().distributionId(), AlertKind.RECORD_KEY_UNKNOWN));
            return false;
        }
        if (!authentic) {
            alerts.add(new IntegrityAlert(candidate.record().distributionId(), AlertKind.FORGED_MARK));
        }
        return authentic;
    }

    /** Step 4b / 7d: a record that never sent a byte cannot explain a copy outside the server. */
    private static boolean acceptState(DistributionRecord record, List<IntegrityAlert> alerts) {
        if (record.state().mayHaveSentBytes()) {
            return true;
        }
        alerts.add(new IntegrityAlert(record.distributionId(), AlertKind.NEVER_SENT));
        return false;
    }

    private static DistributionMatch match(DistributionRecord record, Evidence evidence, int pages) {
        return new DistributionMatch(record.distributionId(), record.documentId(), record.versionId(),
                record.state(), evidence, pages);
    }

    /** Each distinct mark with the number of pages it appears on, in order of first appearance. */
    private static Map<FoundMark, Integer> distinctMarks(List<PageMarks> pages) {
        Map<FoundMark, Integer> marks = new LinkedHashMap<>();
        for (PageMarks page : pages) {
            page.discreetMarks().stream().distinct().forEach(m -> marks.merge(m, 1, Integer::sum));
        }
        return marks;
    }

    private static Verdict verdict(List<DistributionMatch> matches) {
        if (matches.stream().anyMatch(m -> m.evidence() == Evidence.EXACT_FINGERPRINT)) {
            return Verdict.EXACT_MATCH;
        }
        long distributions = matches.stream().map(DistributionMatch::distributionId).distinct().count();
        if (distributions == 1) {
            return Verdict.MARK_MATCH;
        }
        return distributions > 1 ? Verdict.MULTIPLE_DISTRIBUTIONS : Verdict.INCONCLUSIVE;
    }

    private static boolean isPdf(byte[] bytes) {
        return bytes.length >= 5 && new String(bytes, 0, 5, StandardCharsets.ISO_8859_1).equals("%PDF-");
    }

    private void audit(AuditEventType type, UserId actor, UUID objectId, AuditOutcome outcome,
            CorrelationId correlationId, String detail) {
        auditLog.append(AuditEvent.of(clock.instant(), type, actor, objectId, outcome, correlationId, detail));
    }
}
