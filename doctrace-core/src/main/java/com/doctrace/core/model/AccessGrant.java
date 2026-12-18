package com.doctrace.core.model;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import java.time.Instant;
import java.util.UUID;

/**
 * One ACL entry: {@code grantee} may download copies of {@code documentId} (BF-06).
 * A grant is never deleted: revoking it records when, so the history stays available.
 *
 * @param expiresAt optional end of validity; {@code null} means no expiry
 * @param revokedAt when it was revoked, or {@code null} if it is not revoked
 */
public record AccessGrant(
        UUID grantId,
        DocumentId documentId,
        UserId grantee,
        Instant grantedAt,
        Instant expiresAt,
        Instant revokedAt) {

    public AccessGrant {
        if (grantId == null || documentId == null || grantee == null || grantedAt == null) {
            throw new InvalidInputException("grantId, documentId, grantee and grantedAt are required");
        }
        if (expiresAt != null && !expiresAt.isAfter(grantedAt)) {
            throw new InvalidInputException("expiresAt must be after grantedAt");
        }
        if (revokedAt != null && revokedAt.isBefore(grantedAt)) {
            throw new InvalidInputException("revokedAt must not be before grantedAt");
        }
    }

    public static AccessGrant of(DocumentId documentId, UserId grantee, Instant grantedAt, Instant expiresAt) {
        return new AccessGrant(UUID.randomUUID(), documentId, grantee, grantedAt, expiresAt, null);
    }

    /** True if the grant is in force at {@code now}: started, not expired, not revoked. */
    public boolean isActiveAt(Instant now) {
        return now != null
                && !now.isBefore(grantedAt)
                && (expiresAt == null || now.isBefore(expiresAt))
                && (revokedAt == null || now.isBefore(revokedAt));
    }

    public AccessGrant revokedAt(Instant at) {
        if (revokedAt != null) {
            return this;
        }
        return new AccessGrant(grantId, documentId, grantee, grantedAt, expiresAt, at);
    }
}
