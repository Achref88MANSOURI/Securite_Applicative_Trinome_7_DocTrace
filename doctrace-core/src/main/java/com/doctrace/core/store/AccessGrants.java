package com.doctrace.core.store;

import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.AccessGrant;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** ACL entries (BF-06). Entries are never deleted, only revoked. */
public interface AccessGrants {

    /** Adds a grant. Fails with a ConflictException if its id is already used. */
    void add(AccessGrant grant);

    /** Marks the grant as revoked at {@code at}. Fails with a ConflictException if it is unknown. */
    void revoke(UUID grantId, Instant at);

    /** Every grant, active or not, for this user and document. */
    List<AccessGrant> find(DocumentId documentId, UserId grantee);

    /** Every grant, active or not, for this document. */
    List<AccessGrant> findByDocument(DocumentId documentId);
}
