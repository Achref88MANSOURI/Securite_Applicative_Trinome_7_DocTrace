package com.doctrace.security.keys;

import com.doctrace.security.crypto.AesGcm;
import com.doctrace.security.crypto.CryptoException;
import com.doctrace.security.crypto.Hkdf;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * The only holder of DocTrace keys (spec 5.8). Other components ask it for an
 * operation (wrap, unwrap, MAC); it never hands out the master keys.
 *
 * <p>Holds one current KEK and one current HMAC master key. Rotation (several key
 * ids side by side) is a later step. Build it with {@link KeyStoreLoader}.
 */
public final class KeyService {

    private static final String HMAC = "HmacSHA256";

    private final String kekId;
    private final SecretKey kek;
    private final String macKeyId;
    private final Map<KeyPurpose, SecretKey> macKeys = new EnumMap<>(KeyPurpose.class);

    KeyService(String kekId, SecretKey kek, String macKeyId, SecretKey macMaster) {
        requireKeyId(kekId);
        requireKeyId(macKeyId);
        if (kekId.equals(macKeyId)) {
            throw new KeyUnavailableException("The KEK and the HMAC key must have different ids");
        }
        AesGcm.requireAes256(kek);
        AesGcm.requireAes256(macMaster);
        byte[] kekBytes = kek.getEncoded();
        byte[] master = macMaster.getEncoded();
        try {
            if (MessageDigest.isEqual(kekBytes, master)) {
                throw new KeyUnavailableException("The KEK and the HMAC key must be different keys");
            }
            for (KeyPurpose purpose : KeyPurpose.values()) {
                byte[] derived = Hkdf.derive(master, null, purpose.label(), 32);
                macKeys.put(purpose, new SecretKeySpec(derived, HMAC));
                Arrays.fill(derived, (byte) 0);
            }
        } finally {
            Arrays.fill(kekBytes, (byte) 0);
            Arrays.fill(master, (byte) 0);
        }
        this.kekId = kekId;
        this.kek = kek;
        this.macKeyId = macKeyId;
    }

    public String currentKekId() {
        return kekId;
    }

    public String currentMacKeyId() {
        return macKeyId;
    }

    /** Encrypts a 32-byte DEK under the current KEK. {@code aad} binds it to its context. */
    public WrappedKey wrapDek(byte[] dek, byte[] aad) {
        if (dek == null || dek.length != AesGcm.KEY_BYTES) {
            throw new CryptoException("A 256-bit data key is required");
        }
        byte[] nonce = AesGcm.newNonce();
        return new WrappedKey(kekId, nonce, AesGcm.encrypt(kek, nonce, aad, dek));
    }

    /** Recovers a DEK. Fails if the KEK is unknown, the context differs or the data was altered. */
    public SecretKey unwrapDek(WrappedKey wrappedKey, byte[] aad) {
        if (wrappedKey == null) {
            throw new CryptoException("Unwrap failed");
        }
        if (!kekId.equals(wrappedKey.kekId())) {
            throw new KeyUnavailableException("Unknown KEK id");
        }
        byte[] dek = AesGcm.decrypt(kek, wrappedKey.nonce(), aad, wrappedKey.wrapped());
        try {
            return new SecretKeySpec(dek, "AES");
        } finally {
            Arrays.fill(dek, (byte) 0);
        }
    }

    /** HMAC-SHA-256 of {@code data} with the key derived for {@code purpose} from key {@code keyId}. */
    public byte[] mac(KeyPurpose purpose, String keyId, byte[] data) {
        if (purpose == null || data == null) {
            throw new CryptoException("MAC failed");
        }
        if (!macKeyId.equals(keyId)) {
            throw new KeyUnavailableException("Unknown HMAC key id");
        }
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(macKeys.get(purpose));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("MAC failed", e);
        }
    }

    @Override
    public String toString() {
        return "KeyService[kekId=" + kekId + ", macKeyId=" + macKeyId + "]";
    }

    private static void requireKeyId(String id) {
        if (id == null || !WrappedKey.KEY_ID.matcher(id).matches()) {
            throw new KeyUnavailableException("Key ids must be 1-64 characters from [A-Za-z0-9._-]");
        }
    }
}
