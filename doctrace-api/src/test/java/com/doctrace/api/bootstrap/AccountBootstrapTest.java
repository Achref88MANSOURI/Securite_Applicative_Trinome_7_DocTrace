package com.doctrace.api.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.model.Role;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AccountBootstrapTest {

    @TempDir
    Path dir;

    @Test
    void loadsAdministratorConfiguredSubjectsRolesAndClearances() throws Exception {
        Path config = dir.resolve("accounts.txt");
        Files.writeString(config, """
                # OIDC subject | roles | clearance | active
                publisher-sub|PUBLISHER,READER|4|true
                auditor-sub|AUDITOR|2|false
                """);

        var accounts = AccountBootstrap.load(config.toAbsolutePath());

        assertEquals(2, accounts.size());
        assertEquals(Set.of(Role.PUBLISHER, Role.READER), accounts.getFirst().roles());
        assertEquals(4, accounts.getFirst().clearance().rank());
        assertTrue(accounts.getFirst().active());
        assertFalse(accounts.getLast().active());
    }

    @Test
    void rejectsDuplicateSubjectsAndInvalidConfigurationWithoutEchoingTheLine() throws Exception {
        Path duplicate = dir.resolve("duplicate.txt");
        Files.writeString(duplicate, "publisher-sub|PUBLISHER|2|true\npublisher-sub|READER|2|true\n");
        NotConfiguredException duplicateError = assertThrows(NotConfiguredException.class,
                () -> AccountBootstrap.load(duplicate.toAbsolutePath()));
        assertTrue(duplicateError.getMessage().contains("line 2"));
        assertFalse(duplicateError.getMessage().contains("publisher-sub"));

        Path invalidRole = dir.resolve("invalid-role.txt");
        Files.writeString(invalidRole, "publisher-sub|SUPERUSER|2|true\n");
        assertThrows(NotConfiguredException.class, () -> AccountBootstrap.load(invalidRole.toAbsolutePath()));

        Path invalidClearance = dir.resolve("invalid-clearance.txt");
        Files.writeString(invalidClearance, "publisher-sub|PUBLISHER|10|true\n");
        assertThrows(NotConfiguredException.class, () -> AccountBootstrap.load(invalidClearance.toAbsolutePath()));
    }

    @Test
    void requiresAnAbsoluteRegularFile() {
        assertThrows(NotConfiguredException.class, () -> AccountBootstrap.load(Path.of("accounts.txt")));
        assertThrows(NotConfiguredException.class, () -> AccountBootstrap.load(dir.toAbsolutePath()));
    }

    @Test
    void rejectsAnEmptyAccountConfiguration() throws Exception {
        Path config = dir.resolve("empty.txt");
        Files.writeString(config, "# configured accounts\n");

        assertThrows(NotConfiguredException.class, () -> AccountBootstrap.load(config.toAbsolutePath()));
    }
}
