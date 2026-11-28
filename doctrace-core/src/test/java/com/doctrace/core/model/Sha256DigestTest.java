package com.doctrace.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.error.InvalidInputException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class Sha256DigestTest {

    /** SHA-256 of the empty string. */
    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    @Test
    void hexRoundTripIsLowerCase() {
        Sha256Digest d = Sha256Digest.fromHex(EMPTY_SHA256.toUpperCase());

        assertEquals(EMPTY_SHA256, d.toHex());
        assertEquals(EMPTY_SHA256, d.toString());
    }

    @Test
    void bytesAreCopiedInAndOut() {
        byte[] raw = new byte[32];
        Sha256Digest d = new Sha256Digest(raw);

        raw[0] = 1;
        assertEquals(0, d.bytes()[0]);

        d.bytes()[1] = 1;
        assertEquals(0, d.bytes()[1]);
    }

    @Test
    void equalityIsByContent() {
        Sha256Digest a = Sha256Digest.fromHex(EMPTY_SHA256);
        Sha256Digest b = Sha256Digest.fromHex(EMPTY_SHA256);
        Sha256Digest c = new Sha256Digest(new byte[32]);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertTrue(a.matches(b));
        assertNotEquals(a, c);
        assertFalse(a.matches(c));
        assertFalse(a.matches(null));
    }

    @Test
    void rejectsWrongByteLengths() {
        assertThrows(InvalidInputException.class, () -> new Sha256Digest(null));
        assertThrows(InvalidInputException.class, () -> new Sha256Digest(new byte[31]));
        assertThrows(InvalidInputException.class, () -> new Sha256Digest(new byte[33]));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b85",    // 63 chars
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b8555",  // 65 chars
        "z3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",   // not hex
        " e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b85"
    })
    void rejectsMalformedHex(String hex) {
        assertThrows(InvalidInputException.class, () -> Sha256Digest.fromHex(hex));
    }
}
