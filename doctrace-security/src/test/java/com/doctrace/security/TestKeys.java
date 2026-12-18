package com.doctrace.security;

import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyStoreLoader;
import com.doctrace.security.keys.KeyStoreSettings;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Throwaway keys for tests. Keystores are written to a JUnit temporary directory,
 * outside the repository, with random keys that exist only for the test run.
 */
public final class TestKeys {

    public static final String KEK_ALIAS = "kek-test";
    public static final String MAC_ALIAS = "hmac-test";

    private static final SecureRandom RANDOM = new SecureRandom();

    private TestKeys() {
    }

    public static char[] password() {
        return "throwaway-test-password".toCharArray();
    }

    public static SecretKey randomKey(String algorithm, int bytes) {
        byte[] raw = new byte[bytes];
        RANDOM.nextBytes(raw);
        return new SecretKeySpec(raw, algorithm);
    }

    public static SecretKey randomAes256() {
        return randomKey("AES", 32);
    }

    /** Writes a PKCS12 keystore holding the given secret keys and returns its path. */
    public static Path writeKeystore(Path dir, String fileName, Map<String, SecretKey> entries) {
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, password());
            KeyStore.PasswordProtection protection = new KeyStore.PasswordProtection(password());
            for (Map.Entry<String, SecretKey> e : entries.entrySet()) {
                store.setEntry(e.getKey(), new KeyStore.SecretKeyEntry(e.getValue()), protection);
            }
            Path file = dir.resolve(fileName);
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                store.store(out, password());
            }
            return file.toAbsolutePath();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not write test keystore", e);
        }
    }

    /** A KeyService loaded through the real loader from a fresh keystore in {@code dir}. */
    public static KeyService keyService(Path dir) {
        Map<String, SecretKey> entries = new LinkedHashMap<>();
        entries.put(KEK_ALIAS, randomAes256());
        entries.put(MAC_ALIAS, randomAes256());
        Path file = writeKeystore(dir, "keys-" + RANDOM.nextInt(Integer.MAX_VALUE) + ".p12", entries);
        return KeyStoreLoader.load(new KeyStoreSettings(file, password(), KEK_ALIAS, MAC_ALIAS));
    }
}
