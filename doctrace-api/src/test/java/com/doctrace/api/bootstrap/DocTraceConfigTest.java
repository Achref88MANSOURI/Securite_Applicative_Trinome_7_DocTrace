package com.doctrace.api.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.id.UserId;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocTraceConfigTest {

    private static final String PASSWORD = "throwaway-test-password";

    @TempDir
    Path dir;

    private Map<String, String> keystoreProps() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, PASSWORD.toCharArray());
        SecureRandom random = new SecureRandom();
        for (String alias : List.of("doctrace-kek", "doctrace-hmac")) {
            byte[] raw = new byte[32];
            random.nextBytes(raw);
            store.setEntry(alias, new KeyStore.SecretKeyEntry(new SecretKeySpec(raw, "AES")),
                    new KeyStore.PasswordProtection(PASSWORD.toCharArray()));
        }
        Path keystore = dir.resolve("keys.p12").toAbsolutePath();
        try (OutputStream out = Files.newOutputStream(keystore)) {
            store.store(out, PASSWORD.toCharArray());
        }
        Path passwordFile = dir.resolve("password").toAbsolutePath();
        Files.writeString(passwordFile, PASSWORD + "\r\n");
        Map<String, String> props = new HashMap<>();
        props.put(DocTraceConfig.KEYSTORE, keystore.toString());
        props.put(DocTraceConfig.PASSWORD_FILE, passwordFile.toString());
        return props;
    }

    @Test
    void theDevSwitchIsOffUnlessExactlyTrue() {
        assertFalse(DocTraceConfig.from(name -> null).allowUnscannedUploads());
        for (String value : new String[] {"TRUE", "True", "yes", "1", " true", ""}) {
            assertFalse(DocTraceConfig.from(name -> DocTraceConfig.ALLOW_UNSCANNED_UPLOADS.equals(name) ? value : null)
                    .allowUnscannedUploads(), value);
        }
        assertTrue(DocTraceConfig.from(name -> DocTraceConfig.ALLOW_UNSCANNED_UPLOADS.equals(name) ? "true" : null)
                .allowUnscannedUploads());
    }

    @Test
    void defaultAliases() {
        DocTraceConfig config = DocTraceConfig.from(name -> null);

        assertEquals("doctrace-kek", config.kekAlias());
        assertEquals("doctrace-hmac", config.hmacAlias());
        assertTrue(config.accountsFile().isEmpty());
    }

    @Test
    void loadsServerSideAccountConfigurationPath() {
        Path file = dir.resolve("accounts.txt").toAbsolutePath();
        DocTraceConfig config = DocTraceConfig.from(name ->
                DocTraceConfig.ACCOUNTS_FILE.equals(name) ? file.toString() : null);

        assertEquals(file, config.accountsFile().orElseThrow());
    }

    @Test
    void loadsKeysFromAKeystoreAndAPasswordFileWithATrailingNewline() throws Exception {
        Map<String, String> props = keystoreProps();

        assertEquals("doctrace-kek", DocTraceConfig.from(props::get).loadKeys().currentKekId());
    }

    @Test
    void missingSettingsAreReportedWithoutSecrets() throws Exception {
        NotConfiguredException none = assertThrows(NotConfiguredException.class,
                () -> DocTraceConfig.from(name -> null).loadKeys());
        assertTrue(none.getMessage().contains(DocTraceConfig.KEYSTORE));

        Map<String, String> props = keystoreProps();
        Files.writeString(Path.of(props.get(DocTraceConfig.PASSWORD_FILE)), "wrong-password");
        NotConfiguredException wrong = assertThrows(NotConfiguredException.class,
                () -> DocTraceConfig.from(props::get).loadKeys());
        assertFalse(wrong.getMessage().contains("wrong-password"));
    }

    @Test
    void thePasswordFileMustBeAnAbsoluteRegularFile() throws Exception {
        Map<String, String> props = keystoreProps();
        props.put(DocTraceConfig.PASSWORD_FILE, "password");
        assertThrows(NotConfiguredException.class, () -> DocTraceConfig.from(props::get).loadKeys());

        props.put(DocTraceConfig.PASSWORD_FILE, dir.toAbsolutePath().toString());
        assertThrows(NotConfiguredException.class, () -> DocTraceConfig.from(props::get).loadKeys());

        Path empty = Files.writeString(dir.resolve("empty"), "\n").toAbsolutePath();
        props.put(DocTraceConfig.PASSWORD_FILE, empty.toString());
        assertThrows(NotConfiguredException.class, () -> DocTraceConfig.from(props::get).loadKeys());
    }

    @Test
    void servicesWithoutKeysReportWhyAndRefuseToRun() {
        try (DocTraceServices services = DocTraceServices.build(DocTraceConfig.from(name -> null),
                java.time.Clock.systemUTC(), java.util.concurrent.Executors.defaultThreadFactory())) {
            assertTrue(services.unavailableReason().isPresent());
            assertThrows(NotConfiguredException.class, services::issue);
            assertThrows(NotConfiguredException.class, services::verification);
            assertThrows(NotConfiguredException.class, services::publication);
        }
    }

    @Test
    void servicesLoadAccountsFromTheServerConfigurationFile() throws Exception {
        Map<String, String> props = keystoreProps();
        Path accounts = dir.resolve("accounts.txt").toAbsolutePath();
        Files.writeString(accounts, "oidc-subject-1|PUBLISHER,READER|4|true\n");
        props.put(DocTraceConfig.ACCOUNTS_FILE, accounts.toString());

        try (DocTraceServices services = DocTraceServices.build(DocTraceConfig.from(props::get),
                java.time.Clock.systemUTC(), java.util.concurrent.Executors.defaultThreadFactory())) {
            var account = services.accounts().find(new UserId("oidc-subject-1")).orElseThrow();
            assertEquals(2, account.roles().size());
            assertEquals(4, account.clearance().rank());
        }
    }
}
