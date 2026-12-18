package com.doctrace.core.model;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import java.time.Instant;

/**
 * Catalogue entry for one published file. The original bytes are stored encrypted
 * elsewhere; this holds only what is needed to check them (SR-10).
 *
 * @param originalSha256 SHA-256 of the original bytes, computed before encryption
 * @param classification confidentiality level; readers need at least this clearance (SR-04)
 */
public record DocumentVersion(
        DocumentId documentId,
        VersionId versionId,
        UserId owner,
        DocumentFormat format,
        long sizeBytes,
        Sha256Digest originalSha256,
        ConfidentialityLevel classification,
        Instant publishedAt) {

    public DocumentVersion {
        require(documentId, "documentId");
        require(versionId, "versionId");
        require(owner, "owner");
        require(format, "format");
        require(originalSha256, "originalSha256");
        require(classification, "classification");
        require(publishedAt, "publishedAt");
        if (sizeBytes < 1 || sizeBytes > DocTraceLimits.MAX_DOCUMENT_BYTES) {
            throw new InvalidInputException("sizeBytes must be between 1 and " + DocTraceLimits.MAX_DOCUMENT_BYTES);
        }
    }

    private static void require(Object value, String field) {
        if (value == null) {
            throw new InvalidInputException(field + " is required");
        }
    }
}
