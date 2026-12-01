package com.doctrace.document.watermark;

import com.doctrace.core.id.DistributionId;

/**
 * A discreet mark read from a PDF. Its content is only a claim: the tag must still be
 * checked against the key before the mark can be used for attribution (Stage 5).
 */
public record FoundMark(DistributionId distributionId, String tagHex) {
}
