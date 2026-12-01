package com.doctrace.api.issue;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.store.AuditLog;
import java.time.Clock;
import java.util.UUID;

/** Writes the audit events of one issue run (SR-15). */
final class IssueAudit {

    private final AuditLog log;
    private final Clock clock;
    private final UserId actor;
    private final CorrelationId correlationId;

    IssueAudit(AuditLog log, Clock clock, UserId actor, CorrelationId correlationId) {
        this.log = log;
        this.clock = clock;
        this.actor = actor;
        this.correlationId = correlationId;
    }

    /** Writes an event; any failure propagates. Used where the event is a precondition. */
    void record(AuditEventType type, UUID objectId, AuditOutcome outcome, String detail) {
        log.append(AuditEvent.of(clock.instant(), type, actor, objectId, outcome, correlationId, detail));
    }

    /**
     * Writes an event on a path that is already failing. If the log itself fails, the
     * error is attached to {@code failure} (when there is one) so it is not lost, and the
     * refusal goes ahead.
     */
    void recordOnFailure(AuditEventType type, UUID objectId, AuditOutcome outcome, String detail,
            Throwable failure) {
        try {
            record(type, objectId, outcome, detail);
        } catch (RuntimeException auditError) {
            if (failure != null) {
                failure.addSuppressed(auditError);
            }
        }
    }
}
