package com.doctrace.core.error;

/**
 * A write was refused because it would overwrite existing data: an identifier already
 * in use, or an update based on a record that has changed since it was read.
 */
public final class ConflictException extends DocTraceException {

    public ConflictException(String message) {
        super(message);
    }
}
