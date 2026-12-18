package com.doctrace.core.model;

/** The four application roles (SRE section 1.1). No role implies access to document content. */
public enum Role {
    ADMIN,
    PUBLISHER,
    READER,
    AUDITOR
}
