package com.doctrace.core.store.memory;

import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.store.DocumentCatalog;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Thread-safe, in-memory {@link DocumentCatalog}. Lost on restart; used until PostgreSQL is added. */
public final class InMemoryDocumentCatalog implements DocumentCatalog {

    private final ConcurrentMap<DocumentId, DocumentVersion> entries = new ConcurrentHashMap<>();

    @Override
    public void add(DocumentVersion version) {
        if (version == null) {
            throw new InvalidInputException("version is required");
        }
        if (entries.putIfAbsent(version.documentId(), version) != null) {
            throw new ConflictException("Document id already in the catalogue");
        }
    }

    @Override
    public Optional<DocumentVersion> find(DocumentId documentId) {
        if (documentId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(documentId));
    }

    @Override
    public List<DocumentVersion> findAll() {
        return List.copyOf(entries.values());
    }
}
