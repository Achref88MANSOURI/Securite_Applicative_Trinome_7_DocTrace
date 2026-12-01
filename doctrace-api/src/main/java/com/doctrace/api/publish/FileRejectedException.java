package com.doctrace.api.publish;

import com.doctrace.core.error.DocTraceException;

/**
 * The uploaded file was refused. The reason is a code (an admission reason such as
 * ACTIVE_CONTENT, or MALWARE_DETECTED) that the publisher may see: it is about their own
 * file and reveals nothing internal.
 */
public final class FileRejectedException extends DocTraceException {

    private final String reasonCode;

    public FileRejectedException(String reasonCode, Throwable cause) {
        super("File rejected: " + reasonCode, cause);
        this.reasonCode = reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
