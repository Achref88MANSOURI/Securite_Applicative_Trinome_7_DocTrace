package com.doctrace.core.distribution;

import com.doctrace.core.error.InvalidInputException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * HMAC-SHA-256 tag over a distribution record, with the identifier of the key that made
 * it (SR-14). Core only carries the tag; the security module computes and checks it.
 */
public record ProofTag(String keyId, byte[] mac) {

    public static final int MAC_LENGTH = 32;

    private static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public ProofTag {
        if (keyId == null || !KEY_ID.matcher(keyId).matches()) {
            throw new InvalidInputException("keyId must be 1-64 characters from [A-Za-z0-9._-]");
        }
        if (mac == null || mac.length != MAC_LENGTH) {
            throw new InvalidInputException("mac must be exactly 32 bytes");
        }
        mac = mac.clone();
    }

    @Override
    public byte[] mac() {
        return mac.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ProofTag other
                && keyId.equals(other.keyId)
                && MessageDigest.isEqual(mac, other.mac);
    }

    @Override
    public int hashCode() {
        return 31 * keyId.hashCode() + Arrays.hashCode(mac);
    }

    /** Never prints the MAC itself. */
    @Override
    public String toString() {
        return "ProofTag[keyId=" + keyId + "]";
    }
}
