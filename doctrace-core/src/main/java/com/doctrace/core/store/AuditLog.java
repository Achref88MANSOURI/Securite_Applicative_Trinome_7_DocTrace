package com.doctrace.core.store;

import com.doctrace.core.audit.AuditEvent;
import java.util.List;

/**
 * Append-only audit log. There is deliberately no update or delete operation (SR-15).
 */
public interface AuditLog {

    /** Adds an event. Fails with a ConflictException if the event id is already present. */
    void append(AuditEvent event);

    /** All events in the order they were appended, as an unmodifiable list. */
    List<AuditEvent> readAll();
}
