package com.doctrace.security.access;

/** Distinguish document consumption from changes reserved to its publisher. */
public enum DocumentAction {
    READ_COPY,
    ISSUE_COPY,       // Request a recipient-specific marked copy (READER+ACL or owning PUBLISHER).
    MANAGE_ACL,       // Owning PUBLISHER only.
    PUBLISH_VERSION  // Owning PUBLISHER only.
}
