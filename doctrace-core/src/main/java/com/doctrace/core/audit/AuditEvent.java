package com.doctrace.core.audit;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.UserId;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One audit event with the fields SR-15 requires. There is no free-text field: the
 * optional detail is an upper-case code, so secrets or document content cannot end up
 * in the log (SR-09). The timestamp is rounded down to the millisecond.
 *
 * @param actor    the user who acted, or {@code null} for an action of the system itself
 * @param objectId the document, version, distribution or investigation concerned
 * @param detail   optional code such as a {@code FailureReason} name, or {@code null}
 */
public record AuditEvent(
        UUID eventId,
        Instant occurredAt,
        AuditEventType type,
        UserId actor,
        UUID objectId,
        AuditOutcome outcome,
        CorrelationId correlationId,
        String detail) {

    private static final Pattern DETAIL = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    public AuditEvent {
        require(eventId, "eventId");
        require(occurredAt, "occurredAt");
        require(type, "type");
        require(objectId, "objectId");
        require(outcome, "outcome");
        require(correlationId, "correlationId");
        occurredAt = occurredAt.truncatedTo(ChronoUnit.MILLIS);
        if (detail != null && !DETAIL.matcher(detail).matches()) {
            throw new InvalidInputException("detail must be an upper-case code of at most 64 characters");
        }
    }

    public static AuditEvent of(
            Instant occurredAt,
            AuditEventType type,
            UserId actor,
            UUID objectId,
            AuditOutcome outcome,
            CorrelationId correlationId,
            String detail) {
        return new AuditEvent(UUID.randomUUID(), occurredAt, type, actor, objectId, outcome, correlationId, detail);
    }

    public Optional<UserId> actorIfAny() {
        return Optional.ofNullable(actor);
    }

    public Optional<String> detailIfAny() {
        return Optional.ofNullable(detail);
    }

    private static void require(Object value, String field) {
        if (value == null) {
            throw new InvalidInputException(field + " is required");
        }
    }
}
