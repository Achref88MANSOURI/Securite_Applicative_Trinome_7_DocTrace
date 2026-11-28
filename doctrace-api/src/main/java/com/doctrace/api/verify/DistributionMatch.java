package com.doctrace.api.verify;

import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.VersionId;

/**
 * A sent distribution the file is linked to. Deliberately holds no recipient: naming a
 * person is outside what this check can establish.
 *
 * @param pagesWithMark pages carrying the authenticated mark; 0 for an exact match
 */
public record DistributionMatch(
        DistributionId distributionId,
        DocumentId documentId,
        VersionId versionId,
        DistributionState state,
        Evidence evidence,
        int pagesWithMark) {
}
