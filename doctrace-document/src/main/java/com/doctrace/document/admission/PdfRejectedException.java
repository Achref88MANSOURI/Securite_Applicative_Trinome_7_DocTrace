package com.doctrace.document.admission;

import com.doctrace.core.error.DocTraceException;

/** A PDF was refused. The message is the reason code only. */
public final class PdfRejectedException extends DocTraceException {

    private final RejectionReason reason;

    public PdfRejectedException(RejectionReason reason) {
        super("PDF rejected: " + reason);
        this.reason = reason;
    }

    public PdfRejectedException(RejectionReason reason, Throwable cause) {
        super("PDF rejected: " + reason, cause);
        this.reason = reason;
    }

    public RejectionReason reason() {
        return reason;
    }
}
