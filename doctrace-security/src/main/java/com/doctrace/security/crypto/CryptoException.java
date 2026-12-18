package com.doctrace.security.crypto;

import com.doctrace.core.error.DocTraceException;

/**
 * Any cryptographic failure: tag mismatch, malformed data, unusable key. The message is
 * deliberately generic, so a caller learns nothing about which check failed (fail-closed).
 */
public final class CryptoException extends DocTraceException {

    public CryptoException(String message) {
        super(message);
    }

    public CryptoException(String message, Throwable cause) {
        super(message, cause);
    }
}
