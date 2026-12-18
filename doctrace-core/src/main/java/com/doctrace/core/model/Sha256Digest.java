package com.doctrace.core.model;

import com.doctrace.core.error.InvalidInputException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * A SHA-256 value (32 bytes). The bytes are copied in and out, so the value cannot be
 * changed after creation. Computing digests is done by the security module.
 */
public record Sha256Digest(byte[] bytes) {

    public static final int LENGTH = 32;

    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{64}");
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    public Sha256Digest {
        if (bytes == null || bytes.length != LENGTH) {
            throw new InvalidInputException("sha256 must be exactly 32 bytes");
        }
        bytes = bytes.clone();
    }

    public static Sha256Digest fromHex(String hex) {
        if (hex == null || !HEX.matcher(hex).matches()) {
            throw new InvalidInputException("sha256 must be 64 hexadecimal characters");
        }
        return new Sha256Digest(HEX_FORMAT.parseHex(hex));
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    /** Lower-case hexadecimal form. */
    public String toHex() {
        return HEX_FORMAT.formatHex(bytes);
    }

    /** Constant-time comparison, so timing does not reveal how many leading bytes match. */
    public boolean matches(Sha256Digest other) {
        return other != null && MessageDigest.isEqual(bytes, other.bytes);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Sha256Digest other && MessageDigest.isEqual(bytes, other.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return toHex();
    }
}
