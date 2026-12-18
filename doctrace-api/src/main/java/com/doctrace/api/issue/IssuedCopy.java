package com.doctrace.api.issue;

import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.model.DocumentFormat;
import com.doctrace.core.model.Sha256Digest;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A checked, recorded copy ready to send, in state EMISSION_ATTEMPTED. It can be written
 * once. Writing records EMITTED before the first byte and SERVER_COMPLETED after the last;
 * an interrupted write records UNDETERMINED (SR-13: "emitted" never means "received").
 */
public final class IssuedCopy {

    private final byte[] content;
    private final DistributionTracker tracker;
    private final IssueAudit audit;
    private final Clock clock;
    private final AtomicBoolean used = new AtomicBoolean();
    private volatile DistributionRecord record;

    IssuedCopy(byte[] content, DistributionRecord record, DistributionTracker tracker, IssueAudit audit, Clock clock) {
        this.content = content;
        this.record = record;
        this.tracker = tracker;
        this.audit = audit;
        this.clock = clock;
    }

    public DistributionId distributionId() {
        return record.distributionId();
    }

    public Sha256Digest sha256() {
        return record.finalSha256();
    }

    public int size() {
        return content.length;
    }

    public String mediaType() {
        return DocumentFormat.PDF.mediaType();
    }

    public DistributionState state() {
        return record.state();
    }

    /**
     * Sends the copy. Can be called once.
     *
     * @throws IssueFailedException if EMITTED cannot be recorded; then nothing is written
     * @throws IOException          if the write fails; the record becomes UNDETERMINED
     */
    public void writeTo(OutputStream out) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("out is required");
        }
        if (!used.compareAndSet(false, true)) {
            throw new IllegalStateException("This copy was already delivered or abandoned");
        }
        try {
            record = tracker.advance(record, record.emitted(clock.instant()));
        } catch (RuntimeException e) {
            IssueFailedException failure = new IssueFailedException(
                    FailureReason.RECORD_PERSISTENCE_FAILED, record.distributionId(), e);
            tracker.tryUndetermined(record, clock.instant(), failure).ifPresent(r -> record = r);
            audit.recordOnFailure(AuditEventType.PROCESSING_FAILURE, record.distributionId().value(),
                    AuditOutcome.FAILURE, "TRANSFER_NOT_STARTED", failure);
            wipe();
            throw failure;
        }
        try {
            out.write(content);
            out.flush();
        } catch (IOException | RuntimeException e) {
            tracker.tryUndetermined(record, clock.instant(), e).ifPresent(r -> record = r);
            audit.recordOnFailure(AuditEventType.PROCESSING_FAILURE, record.distributionId().value(),
                    AuditOutcome.FAILURE, "TRANSFER_INTERRUPTED", e);
            throw e;
        } finally {
            wipe();
        }
        try {
            record = tracker.advance(record, record.serverCompleted(clock.instant()));
        } catch (RuntimeException e) {
            // Every byte was written; only the bookkeeping failed. The outcome is unknown.
            tracker.tryUndetermined(record, clock.instant(), e).ifPresent(r -> record = r);
            audit.recordOnFailure(AuditEventType.PROCESSING_FAILURE, record.distributionId().value(),
                    AuditOutcome.FAILURE, "COMPLETION_NOT_RECORDED", e);
        }
    }

    /** Gives up a copy that will not be sent (for example, the client disconnected first). */
    public void abandon() {
        if (!used.compareAndSet(false, true)) {
            return;
        }
        tracker.tryUndetermined(record, clock.instant(), null).ifPresent(r -> record = r);
        audit.recordOnFailure(AuditEventType.PROCESSING_FAILURE, record.distributionId().value(),
                AuditOutcome.FAILURE, "TRANSFER_ABANDONED", null);
        wipe();
    }

    private void wipe() {
        Arrays.fill(content, (byte) 0);
    }
}
