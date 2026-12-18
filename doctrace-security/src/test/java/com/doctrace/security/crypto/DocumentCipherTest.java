package com.doctrace.security.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.DocTraceException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.VersionId;
import com.doctrace.security.TestKeys;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyUnavailableException;
import com.doctrace.security.keys.WrappedKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SR-07 verification criteria: no key means no content, and any alteration is rejected. */
class DocumentCipherTest {

    private static final byte[] ORIGINAL =
            "%PDF-1.7 confidential payroll for 2026".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path keysDir;

    private KeyService keys;
    private DocumentCipher cipher;
    private DocumentId doc;
    private VersionId version;

    @BeforeEach
    void setUp() {
        keys = TestKeys.keyService(keysDir);
        cipher = new DocumentCipher(keys);
        doc = DocumentId.random();
        version = VersionId.random();
    }

    @Test
    void roundTripReturnsTheExactOriginal() {
        byte[] stored = cipher.encrypt(doc, version, ORIGINAL);

        assertArrayEquals(ORIGINAL, cipher.decrypt(doc, version, stored));
    }

    @Test
    void storedBytesDoNotContainThePlaintext() {
        String stored = new String(cipher.encrypt(doc, version, ORIGINAL), StandardCharsets.ISO_8859_1);

        assertFalse(stored.contains("payroll"));
        assertFalse(stored.contains("%PDF"));
    }

    @Test
    void everyFlippedByteOfTheStoredFormIsRejected() {
        byte[] stored = cipher.encrypt(doc, version, ORIGINAL);

        for (int i = 0; i < stored.length; i++) {
            byte[] tampered = stored.clone();
            tampered[i] ^= 1;
            assertThrows(DocTraceException.class, () -> cipher.decrypt(doc, version, tampered), "byte " + i);
        }
    }

    @Test
    void storedBytesCannotBeSwappedToAnotherDocumentOrVersion() {
        byte[] stored = cipher.encrypt(doc, version, ORIGINAL);

        assertThrows(CryptoException.class, () -> cipher.decrypt(DocumentId.random(), version, stored));
        assertThrows(CryptoException.class, () -> cipher.decrypt(doc, VersionId.random(), stored));
    }

    @Test
    void anotherKeystoreCannotDecrypt(@TempDir Path otherDir) {
        byte[] stored = cipher.encrypt(doc, version, ORIGINAL);
        DocumentCipher other = new DocumentCipher(TestKeys.keyService(otherDir));

        assertThrows(CryptoException.class, () -> other.decrypt(doc, version, stored));
    }

    @Test
    void anUnknownKekIdIsReportedAsUnavailable() {
        EncryptedOriginal parsed = EncryptedOriginal.parse(cipher.encrypt(doc, version, ORIGINAL));
        WrappedKey w = parsed.wrappedDek();
        byte[] relabelled = new EncryptedOriginal(new WrappedKey("other-kek", w.nonce(), w.wrapped()),
                parsed.dataNonce(), parsed.ciphertext()).toBytes();

        assertThrows(KeyUnavailableException.class, () -> cipher.decrypt(doc, version, relabelled));
    }

    @Test
    void eachEncryptionUsesFreshNoncesAndProducesDifferentBytes() {
        Set<String> dataNonces = new HashSet<>();
        Set<String> wrapNonces = new HashSet<>();
        Set<String> ciphertexts = new HashSet<>();
        HexFormat hex = HexFormat.of();
        int samples = 1_000;

        for (int i = 0; i < samples; i++) {
            EncryptedOriginal e = EncryptedOriginal.parse(cipher.encrypt(doc, version, ORIGINAL));
            dataNonces.add(hex.formatHex(e.dataNonce()));
            wrapNonces.add(hex.formatHex(e.wrappedDek().nonce()));
            ciphertexts.add(hex.formatHex(e.ciphertext()));
        }

        assertEquals(samples, dataNonces.size());
        assertEquals(samples, wrapNonces.size());
        assertEquals(samples, ciphertexts.size());
    }

    @Test
    void recordsTheCurrentKekId() {
        EncryptedOriginal e = EncryptedOriginal.parse(cipher.encrypt(doc, version, ORIGINAL));

        assertEquals(TestKeys.KEK_ALIAS, e.wrappedDek().kekId());
        assertNotEquals(keys.currentMacKeyId(), e.wrappedDek().kekId());
    }

    @Test
    void refusesEmptyAndOversizedOriginals() {
        assertThrows(InvalidInputException.class, () -> cipher.encrypt(doc, version, new byte[0]));
        assertThrows(InvalidInputException.class, () -> cipher.encrypt(doc, version, null));
        assertThrows(InvalidInputException.class,
                () -> cipher.encrypt(doc, version, new byte[(int) DocTraceLimits.MAX_DOCUMENT_BYTES + 1]));
        assertThrows(InvalidInputException.class, () -> cipher.encrypt(null, version, ORIGINAL));
    }

    @Test
    void refusesGarbage() {
        assertThrows(CryptoException.class, () -> cipher.decrypt(doc, version, ORIGINAL));
        assertThrows(CryptoException.class, () -> cipher.decrypt(doc, version, new byte[0]));
    }
}
