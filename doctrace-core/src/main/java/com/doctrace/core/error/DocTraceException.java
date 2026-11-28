package com.doctrace.core.error;

/**
 * Base of every DocTrace failure. Messages are written for logs, not for clients,
 * and must never contain secrets, tokens, keys or document content (SR-09).
 */
public abstract class DocTraceException extends RuntimeException {

    protected DocTraceException(String message) {
        super(message);
    }

    protected DocTraceException(String message, Throwable cause) {
        super(message, cause);
    }
}
