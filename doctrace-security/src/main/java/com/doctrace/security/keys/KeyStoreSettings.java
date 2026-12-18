package com.doctrace.security.keys;

import java.nio.file.Path;
import java.util.Arrays;

/**
 * Where the keystore is and which entries to use. The password is copied in and out
 * and never printed. Where the password comes from (Elytron, a vault) is decided at
 * deployment; it must never be in the repository.
 */
public final class KeyStoreSettings {

    private final Path keystore;
    private final char[] password;
    private final String kekAlias;
    private final String macAlias;

    public KeyStoreSettings(Path keystore, char[] password, String kekAlias, String macAlias) {
        if (keystore == null || password == null || password.length == 0 || kekAlias == null || macAlias == null) {
            throw new KeyUnavailableException("Keystore path, password and both aliases are required");
        }
        this.keystore = keystore;
        this.password = password.clone();
        this.kekAlias = kekAlias;
        this.macAlias = macAlias;
    }

    public Path keystore() {
        return keystore;
    }

    public char[] password() {
        return password.clone();
    }

    public String kekAlias() {
        return kekAlias;
    }

    public String macAlias() {
        return macAlias;
    }

    /** Overwrites the stored password copy once it is no longer needed. */
    public void clearPassword() {
        Arrays.fill(password, '\0');
    }

    @Override
    public String toString() {
        return "KeyStoreSettings[keystore=" + keystore + ", kekAlias=" + kekAlias + ", macAlias=" + macAlias + "]";
    }
}
