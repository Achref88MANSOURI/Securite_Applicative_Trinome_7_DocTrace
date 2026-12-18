package com.doctrace.api.web;

import com.doctrace.core.error.DocTraceException;

/** The request body is over the limit for this endpoint: HTTP 413. */
public final class PayloadTooLargeException extends DocTraceException {

    public PayloadTooLargeException() {
        super("Payload too large");
    }
}
