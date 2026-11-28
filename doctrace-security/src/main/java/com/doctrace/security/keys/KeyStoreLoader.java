package com.doctrace.security.keys;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.SecretKey;

/**
 * Builds the {@link KeyService} from a PKCS12 keystore kept outside the repository
 * (spec 5.8, SR-07). Refuses, fail-closed:
 * <ul>
 *   <li>a relative path, a missing file, or a path that is not a regular file;</li>
 *   <li>a keystore located inside a git working tree;</li>
 *   <li>a wrong password, a missing alias, or an entry that is not a secret key;</li>
 *   <li>keys that are not 256-bit AES, or the same key used for both roles.</li>
 * </ul>
 */
public final class KeyStoreLoader {

    private KeyStoreLoader() {
    }

    public static KeyService load(KeyStoreSettings settings) {
        if (settings == null) {
            throw new KeyUnavailableException("Keystore settings are required");
        }
        Path path = settings.keystore();
        requireUsableLocation(path);

        char[] password = settings.password();
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                store.load(in, password);
            }
            SecretKey kek = readSecretKey(store, settings.kekAlias(), password);
            SecretKey mac = readSecretKey(store, settings.macAlias(), password);
            return new KeyService(settings.kekAlias(), kek, settings.macAlias(), mac);
        } catch (IOException | GeneralSecurityException e) {
            // A wrong password surfaces as an IOException; do not say which case it was.
            throw new KeyUnavailableException("Keystore could not be loaded", e);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static void requireUsableLocation(Path path) {
        if (!path.isAbsolute()) {
            throw new KeyUnavailableException("Keystore path must be absolute");
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new KeyUnavailableException("Keystore must be an existing regular file");
        }
        for (Path dir = path.toAbsolutePath().normalize().getParent(); dir != null; dir = dir.getParent()) {
            if (Files.exists(dir.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
                throw new KeyUnavailableException("Keystore must not be inside a git working tree");
            }
        }
    }

    private static SecretKey readSecretKey(KeyStore store, String alias, char[] password)
            throws GeneralSecurityException {
        if (!store.containsAlias(alias)) {
            throw new KeyUnavailableException("Keystore entry not found: " + alias);
        }
        KeyStore.Entry entry = store.getEntry(alias, new KeyStore.PasswordProtection(password));
        if (!(entry instanceof KeyStore.SecretKeyEntry secret)) {
            throw new KeyUnavailableException("Keystore entry is not a secret key: " + alias);
        }
        return secret.getSecretKey();
    }
}
