package com.doctrace.security.crypto;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.security.keys.WrappedKey;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Byte format of an encrypted original, version 1:
 *
 * <pre>
 * "DTE1"                      4 bytes, format marker
 * kekId length                1 byte
 * kekId                       ASCII
 * wrap nonce                  12 bytes
 * wrapped DEK + tag           48 bytes
 * data nonce                  12 bytes
 * ciphertext + tag            the rest (at least 16 bytes)
 * </pre>
 *
 * Parsing is strict: any length that does not match exactly is refused. The format
 * itself is not secret; its integrity comes from the GCM tags.
 */
public record EncryptedOriginal(WrappedKey wrappedDek, byte[] dataNonce, byte[] ciphertext) {

    private static final byte[] MAGIC = "DTE1".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_KEY_ID = 64;

    /** Largest stored form accepted: the largest original plus the format overhead. */
    public static final long MAX_BYTES = DocTraceLimits.MAX_DOCUMENT_BYTES
            + MAGIC.length + 1 + MAX_KEY_ID + AesGcm.NONCE_BYTES + WrappedKey.WRAPPED_BYTES
            + AesGcm.NONCE_BYTES + AesGcm.TAG_BYTES;

    public EncryptedOriginal {
        if (wrappedDek == null) {
            throw new CryptoException("Malformed encrypted original");
        }
        if (dataNonce == null || dataNonce.length != AesGcm.NONCE_BYTES) {
            throw new CryptoException("Malformed encrypted original");
        }
        if (ciphertext == null || ciphertext.length < AesGcm.TAG_BYTES) {
            throw new CryptoException("Malformed encrypted original");
        }
        dataNonce = dataNonce.clone();
        ciphertext = ciphertext.clone();
    }

    @Override
    public byte[] dataNonce() {
        return dataNonce.clone();
    }

    @Override
    public byte[] ciphertext() {
        return ciphertext.clone();
    }

    public byte[] toBytes() {
        byte[] kekId = wrappedDek.kekId().getBytes(StandardCharsets.US_ASCII);
        ByteBuffer out = ByteBuffer.allocate(MAGIC.length + 1 + kekId.length + AesGcm.NONCE_BYTES
                + WrappedKey.WRAPPED_BYTES + AesGcm.NONCE_BYTES + ciphertext.length);
        out.put(MAGIC);
        out.put((byte) kekId.length);
        out.put(kekId);
        out.put(wrappedDek.nonce());
        out.put(wrappedDek.wrapped());
        out.put(dataNonce);
        out.put(ciphertext);
        return out.array();
    }

    public static EncryptedOriginal parse(byte[] stored) {
        if (stored == null || stored.length > MAX_BYTES) {
            throw new CryptoException("Malformed encrypted original");
        }
        ByteBuffer in = ByteBuffer.wrap(stored);
        try {
            byte[] magic = new byte[MAGIC.length];
            in.get(magic);
            if (!Arrays.equals(magic, MAGIC)) {
                throw new CryptoException("Malformed encrypted original");
            }
            int kekIdLength = Byte.toUnsignedInt(in.get());
            if (kekIdLength < 1 || kekIdLength > MAX_KEY_ID) {
                throw new CryptoException("Malformed encrypted original");
            }
            byte[] kekId = new byte[kekIdLength];
            in.get(kekId);
            byte[] wrapNonce = new byte[AesGcm.NONCE_BYTES];
            in.get(wrapNonce);
            byte[] wrapped = new byte[WrappedKey.WRAPPED_BYTES];
            in.get(wrapped);
            byte[] dataNonce = new byte[AesGcm.NONCE_BYTES];
            in.get(dataNonce);
            byte[] ciphertext = new byte[in.remaining()];
            in.get(ciphertext);
            return new EncryptedOriginal(
                    new WrappedKey(new String(kekId, StandardCharsets.US_ASCII), wrapNonce, wrapped),
                    dataNonce, ciphertext);
        } catch (java.nio.BufferUnderflowException e) {
            throw new CryptoException("Malformed encrypted original", e);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EncryptedOriginal other
                && wrappedDek.equals(other.wrappedDek)
                && Arrays.equals(dataNonce, other.dataNonce)
                && Arrays.equals(ciphertext, other.ciphertext);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * wrappedDek.hashCode() + Arrays.hashCode(dataNonce)) + Arrays.hashCode(ciphertext);
    }

    @Override
    public String toString() {
        return "EncryptedOriginal[" + wrappedDek + ", ciphertextBytes=" + ciphertext.length + "]";
    }
}
