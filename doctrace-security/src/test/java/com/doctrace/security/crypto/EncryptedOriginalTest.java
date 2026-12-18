package com.doctrace.security.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.security.keys.WrappedKey;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class EncryptedOriginalTest {

    private static EncryptedOriginal sample() {
        return new EncryptedOriginal(new WrappedKey("kek-1", new byte[12], new byte[48]), new byte[12], new byte[20]);
    }

    @Test
    void roundTripsThroughBytes() {
        EncryptedOriginal original = sample();
        byte[] bytes = original.toBytes();

        assertArrayEquals("DTE1".getBytes(StandardCharsets.US_ASCII), Arrays.copyOf(bytes, 4));
        assertEquals(original, EncryptedOriginal.parse(bytes));
    }

    @Test
    void refusesWrongMarkerTruncationAndBadKeyIds() {
        byte[] good = sample().toBytes();

        byte[] badMagic = good.clone();
        badMagic[0] = 'X';
        assertThrows(CryptoException.class, () -> EncryptedOriginal.parse(badMagic));

        for (int length = 0; length < 4 + 1 + 5 + 12 + 48 + 12 + 16; length++) {
            byte[] truncated = Arrays.copyOf(good, length);
            assertThrows(CryptoException.class, () -> EncryptedOriginal.parse(truncated), "length " + length);
        }

        byte[] zeroLengthId = good.clone();
        zeroLengthId[4] = 0;
        assertThrows(CryptoException.class, () -> EncryptedOriginal.parse(zeroLengthId));

        byte[] badIdChar = good.clone();
        badIdChar[5] = ' ';
        assertThrows(CryptoException.class, () -> EncryptedOriginal.parse(badIdChar));

        assertThrows(CryptoException.class, () -> EncryptedOriginal.parse(null));
    }

    @Test
    void refusesInputLargerThanTheLargestPossibleOriginal() {
        assertThrows(CryptoException.class,
                () -> EncryptedOriginal.parse(new byte[(int) EncryptedOriginal.MAX_BYTES + 1]));
    }
}
