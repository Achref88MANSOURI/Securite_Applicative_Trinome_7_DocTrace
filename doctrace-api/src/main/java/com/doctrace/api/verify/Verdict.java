package com.doctrace.api.verify;

/**
 * Outcome of a verification (spec 2.8.3). None of them names a person: a match links the
 * file to a distribution technically, it does not prove who leaked it.
 */
public enum Verdict {
    /** The file is byte-for-byte a copy DocTrace sent. */
    EXACT_MATCH,
    /** The file is not an exact copy, but carries the authenticated mark of one sent distribution. */
    MARK_MATCH,
    /** Authenticated marks of several sent distributions: copies may have been combined. */
    MULTIPLE_DISTRIBUTIONS,
    /** No exact copy and no authenticated mark of a sent distribution. */
    INCONCLUSIVE
}
