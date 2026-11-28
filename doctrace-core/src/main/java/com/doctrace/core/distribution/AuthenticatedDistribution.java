package com.doctrace.core.distribution;

import com.doctrace.core.error.InvalidInputException;

/**
 * A distribution record together with its proof tag: the only form the registry stores.
 * Holding one does not mean the tag is valid; the security module checks it before use.
 */
public record AuthenticatedDistribution(DistributionRecord record, ProofTag tag) {

    public AuthenticatedDistribution {
        if (record == null) {
            throw new InvalidInputException("record is required");
        }
        if (tag == null) {
            throw new InvalidInputException("tag is required");
        }
    }
}
