package com.doctrace.api.publish;

import com.doctrace.core.error.DocTraceException;

/** The antivirus could not scan the file, so it was refused (SR-05). */
public final class ScannerUnavailableException extends DocTraceException {

    public ScannerUnavailableException() {
        super("Malware scanner unavailable");
    }
}
