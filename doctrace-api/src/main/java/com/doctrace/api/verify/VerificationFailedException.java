package com.doctrace.api.verify;

import com.doctrace.core.error.DocTraceException;

/**
 * The verification could not be completed or recorded (registry or audit log failure).
 * No partial result is returned: a result that was not audited does not exist.
 */
public final class VerificationFailedException extends DocTraceException {

    public VerificationFailedException(Throwable cause) {
        super("Verification failed", cause);
    }
}
