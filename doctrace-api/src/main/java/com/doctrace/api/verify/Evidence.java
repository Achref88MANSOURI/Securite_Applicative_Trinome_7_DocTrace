package com.doctrace.api.verify;

/** What links the file to a distribution. */
public enum Evidence {
    /** The file's SHA-256 equals the recorded fingerprint of the sent copy. */
    EXACT_FINGERPRINT,
    /** A discreet mark whose tag checks out against the key and the record. */
    AUTHENTICATED_MARK
}
