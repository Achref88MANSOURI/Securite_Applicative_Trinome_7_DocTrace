package com.doctrace.core.audit;

/** Sensitive operations that must leave an audit event (SR-15). */
public enum AuditEventType {
    PUBLICATION,
    DISTRIBUTION,
    ACCESS_DENIED,
    PROCESSING_FAILURE,
    MARKING_FAILURE,
    VERIFICATION,
    INTEGRITY_ALERT
}
