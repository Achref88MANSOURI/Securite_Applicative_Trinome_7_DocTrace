package com.doctrace.security.keys;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.security.TestKeys;
import com.doctrace.security.crypto.CryptoException;
import com.doctrace.security.crypto.Hkdf;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KeyServiceTest {

    private static final byte[] AAD = "context".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DATA = "record".getBytes(StandardCharsets.US_ASCII);

    private SecretKey kek;
    private SecretKey macMaster;
    private KeyService keys;

    @BeforeEach
    void setUp() {
        kek = TestKeys.randomAes256();
        macMaster = TestKeys.randomAes256();
        keys = new KeyService("kek-1", kek, "hmac-1", macMaster);
    }

    @Test
    void wrapsAndUnwrapsADataKey() {
        byte[] dek = TestKeys.randomAes256().getEncoded();

        WrappedKey wrapped = keys.wrapDek(dek, AAD);

        assertEquals("kek-1", wrapped.kekId());
        assertArrayEquals(dek, keys.unwrapDek(wrapped, AAD).getEncoded());
        assertFalse(Arrays.equals(dek, Arrays.copyOf(wrapped.wrapped(), 32)));
    }

    @Test
    void unwrapFailsForAnotherContextATamperedKeyOrAnUnknownKek() {
        WrappedKey wrapped = keys.wrapDek(TestKeys.randomAes256().getEncoded(), AAD);

        assertThrows(CryptoException.class, () -> keys.unwrapDek(wrapped, "other".getBytes()));

        byte[] altered = wrapped.wrapped();
        altered[0] ^= 1;
        assertThrows(CryptoException.class,
                () -> keys.unwrapDek(new WrappedKey("kek-1", wrapped.nonce(), altered), AAD));

        assertThrows(KeyUnavailableException.class,
                () -> keys.unwrapDek(new WrappedKey("kek-2", wrapped.nonce(), wrapped.wrapped()), AAD));
    }

    @Test
    void refusesToWrapAnythingButA256BitKey() {
        assertThrows(CryptoException.class, () -> keys.wrapDek(new byte[16], AAD));
        assertThrows(CryptoException.class, () -> keys.wrapDek(null, AAD));
    }

    @Test
    void macUsesTheHkdfDerivedKeyNotTheMasterKey() throws Exception {
        byte[] derived = Hkdf.derive(macMaster.getEncoded(), null, KeyPurpose.DISTRIBUTION_PROOF.label(), 32);
        Mac expected = Mac.getInstance("HmacSHA256");
        expected.init(new SecretKeySpec(derived, "HmacSHA256"));
        Mac withMaster = Mac.getInstance("HmacSHA256");
        withMaster.init(new SecretKeySpec(macMaster.getEncoded(), "HmacSHA256"));

        byte[] actual = keys.mac(KeyPurpose.DISTRIBUTION_PROOF, "hmac-1", DATA);

        assertArrayEquals(expected.doFinal(DATA), actual);
        assertFalse(Arrays.equals(withMaster.doFinal(DATA), actual));
        assertArrayEquals(actual, keys.mac(KeyPurpose.DISTRIBUTION_PROOF, "hmac-1", DATA));
    }

    @Test
    void eachPurposeHasItsOwnKey() {
        java.util.Set<String> macs = new java.util.HashSet<>();
        for (KeyPurpose purpose : KeyPurpose.values()) {
            macs.add(HexFormat.of().formatHex(keys.mac(purpose, "hmac-1", DATA)));
        }

        assertEquals(KeyPurpose.values().length, macs.size());
        assertEquals(3, KeyPurpose.values().length);
    }

    @Test
    void macRefusesAnUnknownKeyId() {
        assertThrows(KeyUnavailableException.class, () -> keys.mac(KeyPurpose.DISTRIBUTION_PROOF, "hmac-2", DATA));
        assertThrows(KeyUnavailableException.class, () -> keys.mac(KeyPurpose.DISTRIBUTION_PROOF, null, DATA));
    }

    @Test
    void refusesSharedOrInvalidKeys() {
        assertThrows(KeyUnavailableException.class, () -> new KeyService("same", kek, "same", macMaster));
        assertThrows(KeyUnavailableException.class, () -> new KeyService("kek-1", kek, "hmac-1", kek));
        assertThrows(KeyUnavailableException.class, () -> new KeyService("bad id", kek, "hmac-1", macMaster));
        assertThrows(CryptoException.class,
                () -> new KeyService("kek-1", TestKeys.randomKey("AES", 16), "hmac-1", macMaster));
    }

    @Test
    void toStringShowsIdsOnly() {
        String text = keys.toString();
        HexFormat hex = HexFormat.of();

        assertFalse(text.contains(hex.formatHex(kek.getEncoded())));
        assertFalse(text.contains(hex.formatHex(macMaster.getEncoded())));
        assertEquals("KeyService[kekId=kek-1, macKeyId=hmac-1]", text);
    }
}
