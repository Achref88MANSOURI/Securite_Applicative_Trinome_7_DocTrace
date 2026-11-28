package com.doctrace.core.model;

import com.doctrace.core.error.InvalidInputException;

/**
 * An ordered confidentiality level, used both as a document's classification and as a
 * user's clearance (SR-04). A higher rank is more sensitive. The names shown to users
 * are configured by an ADMIN later (BF-03); only the order matters for access.
 */
public record ConfidentialityLevel(int rank) {

    public static final int MIN_RANK = 1;
    public static final int MAX_RANK = 9;

    public ConfidentialityLevel {
        if (rank < MIN_RANK || rank > MAX_RANK) {
            throw new InvalidInputException("rank must be between " + MIN_RANK + " and " + MAX_RANK);
        }
    }

    /** True if a user with this clearance may see a document classified {@code classification}. */
    public boolean covers(ConfidentialityLevel classification) {
        return classification != null && rank >= classification.rank;
    }
}
