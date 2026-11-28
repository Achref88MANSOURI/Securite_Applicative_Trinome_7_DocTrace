package com.doctrace.core.store.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Accounts, grants and confidentiality levels. */
class InMemoryAccessStoresTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");
    private static final UserId READER = new UserId("reader-a");

    @Test
    void accountsAreSavedReplacedAndFound() {
        InMemoryAccountDirectory directory = new InMemoryAccountDirectory();
        directory.save(new Account(READER, Set.of(Role.READER), new ConfidentialityLevel(2), true));
        directory.save(new Account(READER, Set.of(Role.READER), new ConfidentialityLevel(2), false));

        assertFalse(directory.find(READER).orElseThrow().active());
        assertTrue(directory.find(new UserId("nobody")).isEmpty());
        assertTrue(directory.find(null).isEmpty());
    }

    @Test
    void accountRolesCannotBeChangedFromOutside() {
        Set<Role> roles = EnumSet.of(Role.READER);
        Account account = new Account(READER, roles, new ConfidentialityLevel(1), true);
        roles.add(Role.ADMIN);

        assertFalse(account.hasRole(Role.ADMIN));
        assertThrows(UnsupportedOperationException.class, () -> account.roles().add(Role.ADMIN));
        assertTrue(new Account(READER, Set.of(), new ConfidentialityLevel(1), true).roles().isEmpty());
    }

    @Test
    void clearanceCoversEqualOrLowerLevels() {
        ConfidentialityLevel two = new ConfidentialityLevel(2);

        assertTrue(two.covers(new ConfidentialityLevel(1)));
        assertTrue(two.covers(new ConfidentialityLevel(2)));
        assertFalse(two.covers(new ConfidentialityLevel(3)));
        assertFalse(two.covers(null));
        assertThrows(InvalidInputException.class, () -> new ConfidentialityLevel(0));
        assertThrows(InvalidInputException.class, () -> new ConfidentialityLevel(10));
    }

    @Test
    void grantsAreActiveBetweenStartAndExpiryOrRevocation() {
        DocumentId doc = DocumentId.random();
        AccessGrant open = AccessGrant.of(doc, READER, T0, null);
        AccessGrant expiring = AccessGrant.of(doc, READER, T0, T0.plusSeconds(60));

        assertFalse(open.isActiveAt(T0.minusMillis(1)));
        assertTrue(open.isActiveAt(T0));
        assertTrue(open.isActiveAt(T0.plusSeconds(1_000_000)));
        assertTrue(expiring.isActiveAt(T0.plusSeconds(59)));
        assertFalse(expiring.isActiveAt(T0.plusSeconds(60)));

        AccessGrant revoked = open.revokedAt(T0.plusSeconds(10));
        assertTrue(revoked.isActiveAt(T0.plusSeconds(9)));
        assertFalse(revoked.isActiveAt(T0.plusSeconds(10)));
        assertEquals(revoked, revoked.revokedAt(T0.plusSeconds(20)), "a second revocation changes nothing");
    }

    @Test
    void grantsRejectInconsistentDates() {
        DocumentId doc = DocumentId.random();

        assertThrows(InvalidInputException.class, () -> AccessGrant.of(doc, READER, T0, T0));
        assertThrows(InvalidInputException.class,
                () -> new AccessGrant(UUID.randomUUID(), doc, READER, T0, null, T0.minusSeconds(1)));
        assertThrows(InvalidInputException.class, () -> AccessGrant.of(null, READER, T0, null));
    }

    @Test
    void grantStoreRevokesWithoutDeleting() {
        InMemoryAccessGrants grants = new InMemoryAccessGrants();
        DocumentId doc = DocumentId.random();
        AccessGrant grant = AccessGrant.of(doc, READER, T0, null);
        grants.add(grant);
        grants.add(AccessGrant.of(DocumentId.random(), READER, T0, null));

        grants.revoke(grant.grantId(), T0.plusSeconds(5));

        assertEquals(1, grants.find(doc, READER).size());
        assertEquals(T0.plusSeconds(5), grants.find(doc, READER).getFirst().revokedAt());
        assertTrue(grants.find(doc, new UserId("reader-b")).isEmpty());
        assertThrows(ConflictException.class, () -> grants.add(grant));
        assertThrows(ConflictException.class, () -> grants.revoke(UUID.randomUUID(), T0));
    }
}
