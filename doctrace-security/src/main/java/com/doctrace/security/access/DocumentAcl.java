package com.doctrace.security.access;

import java.util.Map;
import java.util.Objects;

/** Server-loaded immutable snapshot of document ownership, classification and per-user grants. */
public record DocumentAcl(String documentId, String ownerSubject,
                          Map<String, DocumentGrant> readerGrants,
                          boolean active, int classificationLevel) {
    public DocumentAcl {
        if (documentId == null || documentId.isBlank()) throw new IllegalArgumentException("documentId required");
        if (ownerSubject == null || ownerSubject.isBlank()) throw new IllegalArgumentException("ownerSubject required");
        Objects.requireNonNull(readerGrants, "readerGrants");
        readerGrants = Map.copyOf(readerGrants);
        if (readerGrants.keySet().stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("grant subjects must be nonblank");
        }
        if (classificationLevel < 0) throw new IllegalArgumentException("classificationLevel must be nonnegative");
    }
}
