package com.doctrace.security.crypto;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM with a 96-bit nonce and a 128-bit tag (SR-07). Decryption returns nothing
 * unless the tag verifies, so tampered data is never used.
 */
public final class AesGcm {

    public static final int KEY_BYTES = 32;
    public static final int NONCE_BYTES = 12;
    public static final int TAG_BYTES = 16;

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final SecureRandom RANDOM = new SecureRandom();

    private AesGcm() {
    }

    /** A fresh random 96-bit nonce. */
    public static byte[] newNonce() {
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        return nonce;
    }

    /** Returns ciphertext followed by the 16-byte tag. */
    public static byte[] encrypt(SecretKey key, byte[] nonce, byte[] aad, byte[] plaintext) {
        requireAes256(key);
        requireNonce(nonce);
        if (plaintext == null) {
            throw new CryptoException("Encryption failed");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
            if (aad != null) {
                cipher.updateAAD(aad);
            }
            return cipher.doFinal(plaintext);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Encryption failed", e);
        }
    }

    /** Fails with a CryptoException if the key, nonce, authenticated data or ciphertext is wrong. */
    public static byte[] decrypt(SecretKey key, byte[] nonce, byte[] aad, byte[] ciphertextAndTag) {
        requireAes256(key);
        requireNonce(nonce);
        if (ciphertextAndTag == null || ciphertextAndTag.length < TAG_BYTES) {
            throw new CryptoException("Decryption failed");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
            if (aad != null) {
                cipher.updateAAD(aad);
            }
            return cipher.doFinal(ciphertextAndTag);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Decryption failed", e);
        }
    }

    /** Refuses anything other than a 256-bit AES key. */
    public static void requireAes256(SecretKey key) {
        if (key == null || !"AES".equalsIgnoreCase(key.getAlgorithm())) {
            throw new CryptoException("An AES key is required");
        }
        byte[] encoded = key.getEncoded();
        try {
            if (encoded == null || encoded.length != KEY_BYTES) {
                throw new CryptoException("A 256-bit AES key is required");
            }
        } finally {
            if (encoded != null) {
                java.util.Arrays.fill(encoded, (byte) 0);
            }
        }
    }

    private static void requireNonce(byte[] nonce) {
        if (nonce == null || nonce.length != NONCE_BYTES) {
            throw new CryptoException("A 96-bit nonce is required");
        }
    }
}
