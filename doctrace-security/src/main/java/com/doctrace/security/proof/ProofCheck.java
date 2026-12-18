package com.doctrace.security.proof;

/** Outcome of checking a distribution's proof tag (SR-14). Only VALID may be used for attribution. */
public enum ProofCheck {
    /** The tag matches the record under a known key. */
    VALID,
    /** The tag does not match: the record or the tag was altered. Raises an integrity alert. */
    INVALID,
    /** The tag names a key this service does not hold. Treated like INVALID for attribution. */
    UNKNOWN_KEY
}
