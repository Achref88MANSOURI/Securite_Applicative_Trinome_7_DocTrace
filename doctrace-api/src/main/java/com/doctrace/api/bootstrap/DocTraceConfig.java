package com.doctrace.api.bootstrap;

import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyStoreLoader;
import com.doctrace.security.keys.KeyStoreSettings;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.Function;

/**
 * Deployment settings, read from system properties (set in the WildFly configuration,
 * never in the repository):
 * <ul>
 *   <li>{@code doctrace.keystore.path}: absolute path of the PKCS12 keystore;</li>
 *   <li>{@code doctrace.keystore.passwordFile}: absolute path of a file holding its password;</li>
 *   <li>{@code doctrace.keystore.kekAlias} and {@code doctrace.keystore.hmacAlias}: entry names
 *       (defaults {@code doctrace-kek} and {@code doctrace-hmac});</li>
 *   <li>{@code doctrace.accounts.file}: external server-side account/role/clearance mappings;</li>
 *   <li>{@code doctrace.dev.allowUnscannedUploads}: development switch, off unless exactly {@code true}.</li>
 * </ul>
 * The password file is an interim measure; an Elytron credential store replaces it later.
 */
public record DocTraceConfig(
        Optional<Path> keystore,
        Optional<Path> passwordFile,
        Optional<Path> accountsFile,
        String kekAlias,
        String hmacAlias,
        boolean allowUnscannedUploads) {

    public static final String KEYSTORE = "doctrace.keystore.path";
    public static final String PASSWORD_FILE = "doctrace.keystore.passwordFile";
    public static final String ACCOUNTS_FILE = "doctrace.accounts.file";
    public static final String KEK_ALIAS = "doctrace.keystore.kekAlias";
    public static final String HMAC_ALIAS = "doctrace.keystore.hmacAlias";
    public static final String ALLOW_UNSCANNED_UPLOADS = "doctrace.dev.allowUnscannedUploads";

    public static DocTraceConfig fromSystemProperties() {
        return from(System::getProperty);
    }

    public static DocTraceConfig from(Function<String, String> properties) {
        return new DocTraceConfig(
                path(properties.apply(KEYSTORE)),
                path(properties.apply(PASSWORD_FILE)),
                path(properties.apply(ACCOUNTS_FILE)),
                orDefault(properties.apply(KEK_ALIAS), "doctrace-kek"),
                orDefault(properties.apply(HMAC_ALIAS), "doctrace-hmac"),
                "true".equals(properties.apply(ALLOW_UNSCANNED_UPLOADS)));
    }

    /** Loads the keys, or explains (without any secret) why it cannot. */
    public KeyService loadKeys() {
        if (keystore.isEmpty() || passwordFile.isEmpty()) {
            throw new NotConfiguredException("Keystore not configured: set " + KEYSTORE + " and " + PASSWORD_FILE);
        }
        char[] password = readPassword(passwordFile.get());
        try {
            KeyStoreSettings settings = new KeyStoreSettings(keystore.get(), password, kekAlias, hmacAlias);
            try {
                return KeyStoreLoader.load(settings);
            } finally {
                settings.clearPassword();
            }
        } catch (RuntimeException e) {
            throw new NotConfiguredException("Keystore could not be loaded", e);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static char[] readPassword(Path file) {
        if (!file.isAbsolute() || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new NotConfiguredException("Password file must be an absolute path to a regular file");
        }
        byte[] raw;
        try {
            raw = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new NotConfiguredException("Password file could not be read", e);
        }
        try {
            CharBuffer chars = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(raw));
            int end = chars.limit();
            while (end > 0 && (chars.get(end - 1) == '\n' || chars.get(end - 1) == '\r')) {
                end--;
            }
            char[] password = new char[end];
            chars.get(password, 0, end);
            Arrays.fill(chars.array(), '\0');
            if (password.length == 0) {
                throw new NotConfiguredException("Password file is empty");
            }
            return password;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    private static Optional<Path> path(String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(Path.of(value));
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
