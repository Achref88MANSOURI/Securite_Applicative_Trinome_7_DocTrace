package com.doctrace.security.access;

import com.doctrace.core.model.DocumentVersion;

/**
 * Result of an access check. When allowed, carries the catalogue entry that was checked,
 * so the caller works on exactly what the decision was made about.
 */
public record AccessDecision(boolean allowed, DenialReason reason, DocumentVersion document) {

    public static AccessDecision allow(DocumentVersion document) {
        return new AccessDecision(true, null, document);
    }

    public static AccessDecision deny(DenialReason reason) {
        return new AccessDecision(false, reason, null);
    }
}
