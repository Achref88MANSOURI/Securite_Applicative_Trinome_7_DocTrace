package com.doctrace.core.store.memory;

import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.store.AccessGrants;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Thread-safe, in-memory {@link AccessGrants}. Lost on restart; used until PostgreSQL is added. */
public final class InMemoryAccessGrants implements AccessGrants {

    private final ConcurrentMap<UUID, AccessGrant> grants = new ConcurrentHashMap<>();

    @Override
    public void add(AccessGrant grant) {
        if (grant == null) {
            throw new InvalidInputException("grant is required");
        }
        if (grants.putIfAbsent(grant.grantId(), grant) != null) {
            throw new ConflictException("Grant id already used");
        }
    }

    @Override
    public void revoke(UUID grantId, Instant at) {
        if (grantId == null || at == null) {
            throw new InvalidInputException("grantId and at are required");
        }
        if (grants.computeIfPresent(grantId, (id, g) -> g.revokedAt(at)) == null) {
            throw new ConflictException("Unknown grant");
        }
    }

    @Override
    public List<AccessGrant> find(DocumentId documentId, UserId grantee) {
        if (documentId == null || grantee == null) {
            return List.of();
        }
        return grants.values().stream()
                .filter(g -> g.documentId().equals(documentId) && g.grantee().equals(grantee))
                .toList();
    }

    @Override
    public List<AccessGrant> findByDocument(DocumentId documentId) {
        if (documentId == null) {
            return List.of();
        }
        return grants.values().stream()
                .filter(g -> g.documentId().equals(documentId))
                .toList();
    }
}
