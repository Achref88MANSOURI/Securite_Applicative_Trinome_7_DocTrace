package com.doctrace.security.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.security.TestKeys;
import com.doctrace.security.crypto.CryptoException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KeyStoreLoaderTest {

    @TempDir
    Path dir;

    private static KeyStoreSettings settings(Path file) {
        return new KeyStoreSettings(file, TestKeys.password(), TestKeys.KEK_ALIAS, TestKeys.MAC_ALIAS);
    }

    private Path validKeystore() {
        return TestKeys.writeKeystore(dir, "keys.p12", Map.of(
                TestKeys.KEK_ALIAS, TestKeys.randomAes256(),
                TestKeys.MAC_ALIAS, TestKeys.randomAes256()));
    }

    @Test
    void loadsAValidKeystore() {
        KeyService keys = KeyStoreLoader.load(settings(validKeystore()));

        assertEquals(TestKeys.KEK_ALIAS, keys.currentKekId());
        assertEquals(TestKeys.MAC_ALIAS, keys.currentMacKeyId());
    }

    @Test
    void refusesARelativePath() {
        assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(settings(Path.of("keys.p12"))));
    }

    @Test
    void refusesAMissingFileOrADirectory() {
        assertThrows(KeyUnavailableException.class,
                () -> KeyStoreLoader.load(settings(dir.resolve("missing.p12").toAbsolutePath())));
        assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(settings(dir.toAbsolutePath())));
    }

    @Test
    void refusesAKeystoreInsideAGitWorkingTree() throws IOException {
        Files.createDirectory(dir.resolve(".git"));
        Path file = TestKeys.writeKeystore(dir.resolve("config"), "keys.p12", Map.of(
                TestKeys.KEK_ALIAS, TestKeys.randomAes256(),
                TestKeys.MAC_ALIAS, TestKeys.randomAes256()));

        KeyUnavailableException e = assertThrows(KeyUnavailableException.class,
                () -> KeyStoreLoader.load(settings(file)));
        assertEquals("Keystore must not be inside a git working tree", e.getMessage());
    }

    @Test
    void refusesAWrongPasswordWithoutRevealingIt() {
        char[] wrong = "guessed-password-123".toCharArray();
        KeyStoreSettings s = new KeyStoreSettings(validKeystore(), wrong, TestKeys.KEK_ALIAS, TestKeys.MAC_ALIAS);

        KeyUnavailableException e = assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(s));
        assertFalse(e.getMessage().contains("guessed-password-123"));
        assertFalse(s.toString().contains("guessed-password-123"));
    }

    @Test
    void refusesAMissingAlias() {
        Path file = TestKeys.writeKeystore(dir, "only-kek.p12", Map.of(TestKeys.KEK_ALIAS, TestKeys.randomAes256()));

        assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(settings(file)));
    }

    @Test
    void refusesKeysThatAreNotAes256() {
        Path aes128 = TestKeys.writeKeystore(dir, "aes128.p12", Map.of(
                TestKeys.KEK_ALIAS, TestKeys.randomKey("AES", 16),
                TestKeys.MAC_ALIAS, TestKeys.randomAes256()));
        Path hmac = TestKeys.writeKeystore(dir, "hmac.p12", Map.of(
                TestKeys.KEK_ALIAS, TestKeys.randomAes256(),
                TestKeys.MAC_ALIAS, TestKeys.randomKey("HmacSHA256", 32)));

        assertThrows(CryptoException.class, () -> KeyStoreLoader.load(settings(aes128)));
        assertThrows(CryptoException.class, () -> KeyStoreLoader.load(settings(hmac)));
    }

    @Test
    void refusesTheSameKeyForEncryptionAndHmac() {
        SecretKey shared = TestKeys.randomAes256();
        Path file = TestKeys.writeKeystore(dir, "shared.p12", Map.of(
                TestKeys.KEK_ALIAS, shared,
                TestKeys.MAC_ALIAS, shared));

        assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(settings(file)));
        assertThrows(KeyUnavailableException.class, () -> KeyStoreLoader.load(
                new KeyStoreSettings(file, TestKeys.password(), TestKeys.KEK_ALIAS, TestKeys.KEK_ALIAS)));
    }

    @Test
    void settingsKeepTheirOwnCopyOfThePassword() {
        char[] password = TestKeys.password();
        KeyStoreSettings s = new KeyStoreSettings(validKeystore(), password, TestKeys.KEK_ALIAS, TestKeys.MAC_ALIAS);
        password[0] = 'X';

        KeyStoreLoader.load(s);

        s.clearPassword();
        assertEquals('\0', s.password()[0]);
    }
}
