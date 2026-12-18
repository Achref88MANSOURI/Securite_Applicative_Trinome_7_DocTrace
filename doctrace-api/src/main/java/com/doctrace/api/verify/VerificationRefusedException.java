package com.doctrace.api.verify;

import com.doctrace.core.error.DocTraceException;

/** The caller may not run verifications. The reason is in the audit log only. */
public final class VerificationRefusedException extends DocTraceException {

    public VerificationRefusedException() {
        super("Verification not allowed");
    }
}
