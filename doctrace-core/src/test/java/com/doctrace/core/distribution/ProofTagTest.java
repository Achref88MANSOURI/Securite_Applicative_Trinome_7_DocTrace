package com.doctrace.core.distribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.error.InvalidInputException;
import org.junit.jupiter.api.Test;

class ProofTagTest {

    @Test
    void macIsCopiedInAndOut() {
        byte[] mac = new byte[32];
        ProofTag tag = new ProofTag("hmac-2026-11", mac);

        mac[0] = 1;
        assertEquals(0, tag.mac()[0]);

        tag.mac()[1] = 1;
        assertEquals(0, tag.mac()[1]);
    }

    @Test
    void equalityComparesKeyIdAndMacContent() {
        assertEquals(new ProofTag("k1", new byte[32]), new ProofTag("k1", new byte[32]));
        assertNotEquals(new ProofTag("k1", new byte[32]), new ProofTag("k2", new byte[32]));

        byte[] other = new byte[32];
        other[31] = 1;
        assertNotEquals(new ProofTag("k1", new byte[32]), new ProofTag("k1", other));
    }

    @Test
    void rejectsWrongLengthsAndBadKeyIds() {
        assertThrows(InvalidInputException.class, () -> new ProofTag("k1", new byte[31]));
        assertThrows(InvalidInputException.class, () -> new ProofTag("k1", null));
        assertThrows(InvalidInputException.class, () -> new ProofTag("", new byte[32]));
        assertThrows(InvalidInputException.class, () -> new ProofTag("bad key", new byte[32]));
        assertThrows(InvalidInputException.class, () -> new ProofTag("k".repeat(65), new byte[32]));
    }

    @Test
    void toStringDoesNotRevealTheMac() {
        byte[] mac = new byte[32];
        mac[0] = (byte) 0xAB;

        assertFalse(new ProofTag("k1", mac).toString().toLowerCase().contains("ab"));
    }
}
