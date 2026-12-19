package com.doctrace.core.store;

import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.DocumentVersion;
import java.util.List;
import java.util.Optional;

/**
 * Catalogue of published documents. A new edition is a new document (CDC section 7.3),
 * so each document has exactly one version and an entry is never replaced.
 */
public interface DocumentCatalog {

    /** Adds an entry. Fails with a ConflictException if the document id is already used. */
    void add(DocumentVersion version);

    Optional<DocumentVersion> find(DocumentId documentId);

    /** Snapshot of published catalogue entries. */
    List<DocumentVersion> findAll();
}
