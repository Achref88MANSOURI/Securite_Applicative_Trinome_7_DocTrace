package com.doctrace.security.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** CSRF synchronizer token; not an authentication token. Stored only in server session. */
public final class CsrfTokens {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SIZE = 32;

    private CsrfTokens() { }

    public static String generate() {
        byte[] bytes = new byte[SIZE];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean matches(String expected, String supplied) {
        if (expected == null || supplied == null || expected.length() != 43 || supplied.length() != 43) {
            return false;
        }
        // Compare fixed-length ASCII token bytes with a timing-safe primitive.
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                supplied.getBytes(StandardCharsets.US_ASCII));
    }
}
