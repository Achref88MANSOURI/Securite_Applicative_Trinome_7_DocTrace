package com.doctrace.security.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.security.TestKeys;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class AesGcmTest {

    private static final byte[] PLAINTEXT = "confidential".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD = "context".getBytes(StandardCharsets.UTF_8);

    @Test
    void roundTripAddsA16ByteTag() {
        SecretKey key = TestKeys.randomAes256();
        byte[] nonce = AesGcm.newNonce();

        byte[] sealed = AesGcm.encrypt(key, nonce, AAD, PLAINTEXT);

        assertEquals(PLAINTEXT.length + 16, sealed.length);
        assertArrayEquals(PLAINTEXT, AesGcm.decrypt(key, nonce, AAD, sealed));
    }

    @Test
    void everyFlippedByteIsRejected() {
        SecretKey key = TestKeys.randomAes256();
        byte[] nonce = AesGcm.newNonce();
        byte[] sealed = AesGcm.encrypt(key, nonce, AAD, PLAINTEXT);

        for (int i = 0; i < sealed.length; i++) {
            byte[] tampered = sealed.clone();
            tampered[i] ^= 1;
            assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, nonce, AAD, tampered), "byte " + i);
        }
    }

    @Test
    void wrongKeyNonceOrAuthenticatedDataIsRejected() {
        SecretKey key = TestKeys.randomAes256();
        byte[] nonce = AesGcm.newNonce();
        byte[] sealed = AesGcm.encrypt(key, nonce, AAD, PLAINTEXT);

        assertThrows(CryptoException.class, () -> AesGcm.decrypt(TestKeys.randomAes256(), nonce, AAD, sealed));
        assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, AesGcm.newNonce(), AAD, sealed));
        assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, nonce, "other".getBytes(), sealed));
        assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, nonce, null, sealed));
    }

    @Test
    void truncatedCiphertextIsRejected() {
        SecretKey key = TestKeys.randomAes256();
        byte[] nonce = AesGcm.newNonce();

        assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, nonce, AAD, new byte[15]));
        assertThrows(CryptoException.class, () -> AesGcm.decrypt(key, nonce, AAD, null));
    }

    @Test
    void onlyAes256KeysAndNinetySixBitNoncesAreAccepted() {
        byte[] nonce = AesGcm.newNonce();

        assertThrows(CryptoException.class, () -> AesGcm.encrypt(TestKeys.randomKey("AES", 16), nonce, AAD, PLAINTEXT));
        assertThrows(CryptoException.class, () -> AesGcm.encrypt(TestKeys.randomKey("AES", 24), nonce, AAD, PLAINTEXT));
        assertThrows(CryptoException.class, () -> AesGcm.encrypt(TestKeys.randomKey("HmacSHA256", 32), nonce, AAD, PLAINTEXT));
        assertThrows(CryptoException.class, () -> AesGcm.encrypt(null, nonce, AAD, PLAINTEXT));
        assertThrows(CryptoException.class, () -> AesGcm.encrypt(TestKeys.randomAes256(), new byte[16], AAD, PLAINTEXT));
    }

    @Test
    void noncesDoNotRepeatOnASample() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            seen.add(HexFormat.of().formatHex(AesGcm.newNonce()));
        }
        assertEquals(10_000, seen.size());
    }
}
