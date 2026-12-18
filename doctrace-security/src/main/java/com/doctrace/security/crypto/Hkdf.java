package com.doctrace.security.crypto;

import java.security.GeneralSecurityException;
import javax.crypto.KDF;
import javax.crypto.spec.HKDFParameterSpec;

/** HKDF-SHA256 (RFC 5869) through the JDK key derivation API. */
public final class Hkdf {

    private Hkdf() {
    }

    /**
     * @param ikm    input key material
     * @param salt   optional salt; {@code null} or empty means the RFC default (zeros)
     * @param info   context label; distinct labels give independent keys
     * @param length number of output bytes, 1 to 8160
     */
    public static byte[] derive(byte[] ikm, byte[] salt, byte[] info, int length) {
        if (ikm == null || ikm.length == 0 || info == null || length < 1 || length > 255 * 32) {
            throw new CryptoException("Invalid key derivation parameters");
        }
        try {
            HKDFParameterSpec.Builder extract = HKDFParameterSpec.ofExtract().addIKM(ikm);
            if (salt != null && salt.length > 0) {
                extract.addSalt(salt);
            }
            return KDF.getInstance("HKDF-SHA256").deriveData(extract.thenExpand(info, length));
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Key derivation failed", e);
        }
    }
}
