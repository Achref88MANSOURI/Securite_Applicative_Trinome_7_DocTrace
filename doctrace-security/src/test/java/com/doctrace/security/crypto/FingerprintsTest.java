package com.doctrace.security.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.model.Sha256Digest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FingerprintsTest {

    @Test
    void matchesKnownSha256Vectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                Fingerprints.sha256(new byte[0]).toHex());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Fingerprints.sha256("abc".getBytes(StandardCharsets.US_ASCII)).toHex());
    }

    @Test
    void detectsASingleChangedByte() {
        byte[] original = "original document".getBytes(StandardCharsets.UTF_8);
        Sha256Digest published = Fingerprints.sha256(original);

        assertTrue(Fingerprints.matches(original, published));

        byte[] altered = original.clone();
        altered[0] ^= 1;
        assertFalse(Fingerprints.matches(altered, published));
        assertFalse(Fingerprints.matches(original, null));
    }

    @Test
    void refusesNullData() {
        assertThrows(InvalidInputException.class, () -> Fingerprints.sha256(null));
    }
}
