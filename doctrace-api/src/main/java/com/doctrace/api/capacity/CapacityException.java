package com.doctrace.api.capacity;

import com.doctrace.core.error.DocTraceException;

/**
 * A request was refused to protect the service (SR-19, spec 5.6). No job was started for
 * it, or the job's result was discarded.
 */
public final class CapacityException extends DocTraceException {

    public enum Kind {
        /** The caller used up a quota: HTTP 429. */
        QUOTA,
        /** All workers busy and the queue full: HTTP 503. */
        BUSY,
        /** The job did not finish in time: HTTP 503. */
        TIMEOUT
    }

    private final Kind kind;
    private final long retryAfterSeconds;

    public CapacityException(Kind kind, long retryAfterSeconds) {
        super("Capacity refusal: " + kind);
        this.kind = kind;
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public Kind kind() {
        return kind;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
