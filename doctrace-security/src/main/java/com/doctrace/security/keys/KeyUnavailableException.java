package com.doctrace.security.keys;

import com.doctrace.core.error.DocTraceException;

/** A keystore, alias or key id is missing or unusable. Messages never contain passwords or key bytes. */
public final class KeyUnavailableException extends DocTraceException {

    public KeyUnavailableException(String message) {
        super(message);
    }

    public KeyUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
