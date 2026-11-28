package com.doctrace.api.bootstrap;

import com.doctrace.core.error.DocTraceException;

/** The service cannot run because its keys are missing or invalid. Clients see HTTP 503 only. */
public final class NotConfiguredException extends DocTraceException {

    public NotConfiguredException(String message) {
        super(message);
    }

    public NotConfiguredException(String message, Throwable cause) {
        super(message, cause);
    }
}
