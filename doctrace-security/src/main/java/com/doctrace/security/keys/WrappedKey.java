package com.doctrace.security.keys;

import com.doctrace.security.crypto.AesGcm;
import com.doctrace.security.crypto.CryptoException;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * A data key (DEK) encrypted with AES-256-GCM under a master key (KEK).
 *
 * @param kekId   identifier of the KEK that wrapped it
 * @param nonce   96-bit nonce used for the wrap
 * @param wrapped the encrypted 32-byte DEK followed by its 16-byte tag
 */
public record WrappedKey(String kekId, byte[] nonce, byte[] wrapped) {

    public static final int WRAPPED_BYTES = AesGcm.KEY_BYTES + AesGcm.TAG_BYTES;

    static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public WrappedKey {
        if (kekId == null || !KEY_ID.matcher(kekId).matches()) {
            throw new CryptoException("Invalid key id");
        }
        if (nonce == null || nonce.length != AesGcm.NONCE_BYTES) {
            throw new CryptoException("Invalid nonce");
        }
        if (wrapped == null || wrapped.length != WRAPPED_BYTES) {
            throw new CryptoException("Invalid wrapped key");
        }
        nonce = nonce.clone();
        wrapped = wrapped.clone();
    }

    @Override
    public byte[] nonce() {
        return nonce.clone();
    }

    @Override
    public byte[] wrapped() {
        return wrapped.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof WrappedKey other
                && kekId.equals(other.kekId)
                && Arrays.equals(nonce, other.nonce)
                && Arrays.equals(wrapped, other.wrapped);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * kekId.hashCode() + Arrays.hashCode(nonce)) + Arrays.hashCode(wrapped);
    }

    @Override
    public String toString() {
        return "WrappedKey[kekId=" + kekId + "]";
    }
}
