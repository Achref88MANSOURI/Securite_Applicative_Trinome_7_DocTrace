package com.doctrace.security.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/** Known-answer tests from RFC 5869, appendix A. */
class HkdfTest {

    private static final HexFormat HEX = HexFormat.of();

    @Test
    void rfc5869TestCase1() {
        byte[] okm = Hkdf.derive(
                HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),
                HEX.parseHex("000102030405060708090a0b0c"),
                HEX.parseHex("f0f1f2f3f4f5f6f7f8f9"),
                42);

        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
                HEX.formatHex(okm));
    }

    @Test
    void rfc5869TestCase3WithoutSaltOrInfo() {
        byte[] okm = Hkdf.derive(HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"), null, new byte[0], 42);

        assertEquals("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8",
                HEX.formatHex(okm));
    }

    @Test
    void differentLabelsGiveIndependentKeys() {
        byte[] ikm = new byte[32];
        Arrays.fill(ikm, (byte) 7);

        byte[] a = Hkdf.derive(ikm, null, "label-a".getBytes(), 32);
        byte[] b = Hkdf.derive(ikm, null, "label-b".getBytes(), 32);

        assertFalse(Arrays.equals(a, b));
        assertArrayEquals(a, Hkdf.derive(ikm, null, "label-a".getBytes(), 32));
    }

    @Test
    void refusesInvalidParameters() {
        assertThrows(CryptoException.class, () -> Hkdf.derive(null, null, new byte[0], 32));
        assertThrows(CryptoException.class, () -> Hkdf.derive(new byte[0], null, new byte[0], 32));
        assertThrows(CryptoException.class, () -> Hkdf.derive(new byte[32], null, null, 32));
        assertThrows(CryptoException.class, () -> Hkdf.derive(new byte[32], null, new byte[0], 0));
        assertThrows(CryptoException.class, () -> Hkdf.derive(new byte[32], null, new byte[0], 255 * 32 + 1));
    }
}
