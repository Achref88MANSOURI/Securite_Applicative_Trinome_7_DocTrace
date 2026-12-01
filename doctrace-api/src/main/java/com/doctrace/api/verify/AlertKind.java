package com.doctrace.api.verify;

/** Why a record or a mark was excluded and reported (SR-14). */
public enum AlertKind {
    /** The record's HMAC does not match: the record or its tag was altered. */
    RECORD_TAG_INVALID,
    /** The record's tag names a key this server does not hold. */
    RECORD_KEY_UNKNOWN,
    /** The record says no byte was ever sent, yet the file or its mark exists. */
    NEVER_SENT,
    /** The mark names a real distribution but its tag is wrong: likely forged to blame someone. */
    FORGED_MARK
}
