package com.doctrace.document.watermark;

import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.DocTraceException;

/**
 * Marking or the read-back check failed. No copy exists when this is thrown.
 * The reason is MARKING_FAILED or MARK_VERIFICATION_FAILED.
 */
public final class MarkingException extends DocTraceException {

    private final FailureReason reason;

    public MarkingException(FailureReason reason) {
        super("Marking failed: " + reason);
        this.reason = reason;
    }

    public MarkingException(FailureReason reason, Throwable cause) {
        super("Marking failed: " + reason, cause);
        this.reason = reason;
    }

    public FailureReason reason() {
        return reason;
    }
}
