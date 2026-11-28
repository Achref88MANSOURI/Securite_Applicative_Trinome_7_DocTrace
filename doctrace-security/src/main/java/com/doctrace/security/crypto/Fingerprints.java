package com.doctrace.security.crypto;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.model.Sha256Digest;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256 fingerprints of exact bytes (SR-10, SR-13). */
public final class Fingerprints {

    private Fingerprints() {
    }

    public static Sha256Digest sha256(byte[] data) {
        if (data == null) {
            throw new InvalidInputException("data is required");
        }
        try {
            return new Sha256Digest(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            // Every Java platform must provide SHA-256.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** True only if {@code data} hashes to {@code expected}; constant-time comparison. */
    public static boolean matches(byte[] data, Sha256Digest expected) {
        return expected != null && expected.matches(sha256(data));
    }
}
