package com.doctrace.security.access;

/**
 * Why access was refused. Written to the audit log only; the caller always gets the
 * same answer whatever the reason, so it cannot learn whether a document exists (spec 5.7).
 */
public enum DenialReason {
    UNKNOWN_DOCUMENT,
    UNKNOWN_ACCOUNT,
    ACCOUNT_INACTIVE,
    ROLE_NOT_ALLOWED,
    NO_ACTIVE_GRANT,
    CLEARANCE_TOO_LOW
}
