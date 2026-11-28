package com.doctrace.security.crypto;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.VersionId;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.WrappedKey;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encryption at rest of originals (SR-07, spec 5.8).
 * <ul>
 *   <li>Each version gets its own random 256-bit DEK, used for that one encryption only,
 *       so a nonce is never reused under the same key.</li>
 *   <li>The DEK is wrapped by the KEK held in {@link KeyService}; only the wrapped form is stored.</li>
 *   <li>The authenticated data binds the ciphertext to documentId and versionId, so a stored
 *       file cannot be swapped for another without the tag failing.</li>
 *   <li>Decryption returns the plaintext only after the tag has verified.</li>
 * </ul>
 */
public final class DocumentCipher {

    private static final byte[] DATA_LABEL = "DOCTRACE-DOC-v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DEK_LABEL = "DOCTRACE-DEK-v1".getBytes(StandardCharsets.US_ASCII);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final KeyService keys;

    public DocumentCipher(KeyService keys) {
        if (keys == null) {
            throw new InvalidInputException("keys are required");
        }
        this.keys = keys;
    }

    /** Returns the bytes to store for this version. */
    public byte[] encrypt(DocumentId documentId, VersionId versionId, byte[] original) {
        requireIds(documentId, versionId);
        if (original == null || original.length == 0 || original.length > DocTraceLimits.MAX_DOCUMENT_BYTES) {
            throw new InvalidInputException("original must be between 1 and "
                    + DocTraceLimits.MAX_DOCUMENT_BYTES + " bytes");
        }
        byte[] dekBytes = new byte[AesGcm.KEY_BYTES];
        RANDOM.nextBytes(dekBytes);
        try {
            SecretKey dek = new SecretKeySpec(dekBytes, "AES");
            byte[] dataNonce = AesGcm.newNonce();
            byte[] ciphertext = AesGcm.encrypt(dek, dataNonce, dataAad(documentId, versionId), original);
            WrappedKey wrapped = keys.wrapDek(dekBytes, dekAad(documentId, versionId, keys.currentKekId()));
            return new EncryptedOriginal(wrapped, dataNonce, ciphertext).toBytes();
        } finally {
            Arrays.fill(dekBytes, (byte) 0);
        }
    }

    /**
     * Returns the original bytes. Fails with a CryptoException if the stored bytes were
     * altered, belong to another document or version, or were made with another key.
     */
    public byte[] decrypt(DocumentId documentId, VersionId versionId, byte[] stored) {
        requireIds(documentId, versionId);
        EncryptedOriginal parsed = EncryptedOriginal.parse(stored);
        WrappedKey wrapped = parsed.wrappedDek();
        SecretKey dek = keys.unwrapDek(wrapped, dekAad(documentId, versionId, wrapped.kekId()));
        return AesGcm.decrypt(dek, parsed.dataNonce(), dataAad(documentId, versionId), parsed.ciphertext());
    }

    private static byte[] dataAad(DocumentId documentId, VersionId versionId) {
        return ByteBuffer.allocate(DATA_LABEL.length + 32)
                .put(DATA_LABEL)
                .put(uuidBytes(documentId.value()))
                .put(uuidBytes(versionId.value()))
                .array();
    }

    private static byte[] dekAad(DocumentId documentId, VersionId versionId, String kekId) {
        byte[] id = kekId.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(DEK_LABEL.length + 32 + 1 + id.length)
                .put(DEK_LABEL)
                .put(uuidBytes(documentId.value()))
                .put(uuidBytes(versionId.value()))
                .put((byte) id.length)
                .put(id)
                .array();
    }

    private static byte[] uuidBytes(UUID uuid) {
        return ByteBuffer.allocate(16)
                .putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits())
                .array();
    }

    private static void requireIds(DocumentId documentId, VersionId versionId) {
        if (documentId == null || versionId == null) {
            throw new InvalidInputException("documentId and versionId are required");
        }
    }
}
