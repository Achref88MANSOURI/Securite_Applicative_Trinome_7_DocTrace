package com.doctrace.api.publish;

import com.doctrace.core.error.DocTraceException;

/** The caller may not publish. The reason is in the audit log only. */
public final class PublicationRefusedException extends DocTraceException {

    public PublicationRefusedException() {
        super("Publication not allowed");
    }
}
