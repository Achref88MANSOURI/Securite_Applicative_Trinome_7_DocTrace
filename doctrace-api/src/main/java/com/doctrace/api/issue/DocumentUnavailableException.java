package com.doctrace.api.issue;

import com.doctrace.core.error.DocTraceException;

/**
 * The document cannot be issued to this caller. Thrown alike when the document does not
 * exist and when access is refused, with the same message, so the caller cannot tell the
 * two apart (spec 5.7). The real reason is in the audit log only.
 */
public final class DocumentUnavailableException extends DocTraceException {

    public DocumentUnavailableException() {
        super("Document not available");
    }
}
