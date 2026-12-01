package com.doctrace.api.web;

import com.doctrace.core.error.DocTraceException;

/** No verified identity on the request: HTTP 401. */
public final class NotAuthenticatedException extends DocTraceException {

    public NotAuthenticatedException() {
        super("Not authenticated");
    }
}
