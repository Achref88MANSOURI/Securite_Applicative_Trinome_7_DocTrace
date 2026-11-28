package com.doctrace.core.store.memory;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.store.AuditLog;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Thread-safe, in-memory {@link AuditLog}. Lost on restart; used until PostgreSQL is added. */
public final class InMemoryAuditLog implements AuditLog {

    private final List<AuditEvent> events = new ArrayList<>();
    private final Set<UUID> ids = new HashSet<>();

    @Override
    public synchronized void append(AuditEvent event) {
        if (event == null) {
            throw new InvalidInputException("event is required");
        }
        if (!ids.add(event.eventId())) {
            throw new ConflictException("Audit event id already present");
        }
        events.add(event);
    }

    @Override
    public synchronized List<AuditEvent> readAll() {
        return List.copyOf(events);
    }
}
