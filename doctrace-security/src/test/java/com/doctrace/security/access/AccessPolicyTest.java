package com.doctrace.security.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.DocumentFormat;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Role;
import com.doctrace.core.model.Sha256Digest;
import com.doctrace.core.store.memory.InMemoryAccessGrants;
import com.doctrace.core.store.memory.InMemoryAccountDirectory;
import com.doctrace.core.store.memory.InMemoryDocumentCatalog;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** SR-03 / SR-04 verification criteria for downloads: refused unless every condition holds. */
class AccessPolicyTest {

    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");
    private static final UserId READER = new UserId("reader-a");
    private static final UserId OWNER = new UserId("publisher-1");

    private InMemoryAccountDirectory accounts;
    private InMemoryAccessGrants grants;
    private InMemoryDocumentCatalog catalog;
    private AccessPolicy policy;
    private DocumentId doc;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccountDirectory();
        grants = new InMemoryAccessGrants();
        catalog = new InMemoryDocumentCatalog();
        policy = new AccessPolicy(accounts, grants, catalog, Clock.fixed(NOW, ZoneOffset.UTC));
        doc = DocumentId.random();
        catalog.add(new DocumentVersion(doc, VersionId.random(), OWNER, DocumentFormat.PDF, 100,
                new Sha256Digest(new byte[32]), new ConfidentialityLevel(2), NOW.minusSeconds(3600)));
        account(READER, Set.of(Role.READER), 2, true);
        grants.add(AccessGrant.of(doc, READER, NOW.minusSeconds(60), null));
    }

    private void account(UserId id, Set<Role> roles, int clearance, boolean active) {
        accounts.save(new Account(id, roles, new ConfidentialityLevel(clearance), active));
    }

    private void assertDenied(DenialReason expected, UserId caller, DocumentId documentId) {
        AccessDecision d = policy.decideDownload(caller, documentId);
        assertFalse(d.allowed());
        assertEquals(expected, d.reason());
        assertNull(d.document(), "a refusal carries no document data");
    }

    @Test
    void aReaderWithAnActiveGrantAndEnoughClearanceMayDownload() {
        AccessDecision d = policy.decideDownload(READER, doc);

        assertTrue(d.allowed());
        assertEquals(doc, d.document().documentId());
    }

    @Test
    void anUnknownDocumentIsRefused() {
        assertDenied(DenialReason.UNKNOWN_DOCUMENT, READER, DocumentId.random());
    }

    @Test
    void anotherDocumentIdIsRefusedEvenForAnAuthorisedReader() {
        DocumentId other = DocumentId.random();
        catalog.add(new DocumentVersion(other, VersionId.random(), OWNER, DocumentFormat.PDF, 100,
                new Sha256Digest(new byte[32]), new ConfidentialityLevel(1), NOW));

        assertDenied(DenialReason.NO_ACTIVE_GRANT, READER, other);
    }

    @Test
    void unknownAndInactiveAccountsAreRefused() {
        assertDenied(DenialReason.UNKNOWN_ACCOUNT, new UserId("stranger"), doc);
        assertDenied(DenialReason.UNKNOWN_ACCOUNT, null, doc);

        account(READER, Set.of(Role.READER), 2, false);
        assertDenied(DenialReason.ACCOUNT_INACTIVE, READER, doc);
    }

    @Test
    void adminAndAuditorNeverDownloadEvenWithAGrant() {
        for (Role role : new Role[] {Role.ADMIN, Role.AUDITOR}) {
            UserId user = new UserId("user-" + role.name().toLowerCase());
            account(user, Set.of(role), 9, true);
            grants.add(AccessGrant.of(doc, user, NOW.minusSeconds(60), null));

            assertDenied(DenialReason.ROLE_NOT_ALLOWED, user, doc);
        }
    }

    @Test
    void anAccountWithoutRolesIsRefused() {
        account(READER, Set.of(), 2, true);

        assertDenied(DenialReason.ROLE_NOT_ALLOWED, READER, doc);
    }

    @Test
    void theOwnerNeedsAGrantLikeAnyoneElse() {
        account(OWNER, Set.of(Role.PUBLISHER), 9, true);
        assertDenied(DenialReason.NO_ACTIVE_GRANT, OWNER, doc);

        grants.add(AccessGrant.of(doc, OWNER, NOW.minusSeconds(1), null));
        assertTrue(policy.decideDownload(OWNER, doc).allowed());
    }

    @Test
    void expiredRevokedAndFutureGrantsAreRefused() {
        UserId user = new UserId("reader-b");
        account(user, Set.of(Role.READER), 2, true);

        grants.add(AccessGrant.of(doc, user, NOW.minusSeconds(120), NOW.minusSeconds(1)));
        assertDenied(DenialReason.NO_ACTIVE_GRANT, user, doc);

        AccessGrant revoked = AccessGrant.of(doc, user, NOW.minusSeconds(120), null);
        grants.add(revoked);
        grants.revoke(revoked.grantId(), NOW.minusSeconds(1));
        assertDenied(DenialReason.NO_ACTIVE_GRANT, user, doc);

        grants.add(AccessGrant.of(doc, user, NOW.plusSeconds(60), null));
        assertDenied(DenialReason.NO_ACTIVE_GRANT, user, doc);
    }

    @Test
    void aRevocationTakesEffectOnTheNextCheck() {
        AccessGrant grant = grants.find(doc, READER).getFirst();
        assertTrue(policy.decideDownload(READER, doc).allowed());

        grants.revoke(grant.grantId(), NOW);

        assertDenied(DenialReason.NO_ACTIVE_GRANT, READER, doc);
    }

    @Test
    void onlyAnActiveAuditorMayVerify() {
        UserId auditor = new UserId("auditor-1");
        account(auditor, Set.of(Role.AUDITOR), 1, true);
        assertTrue(policy.decideVerification(auditor).allowed());
        assertNull(policy.decideVerification(auditor).document());

        for (Role role : new Role[] {Role.ADMIN, Role.PUBLISHER, Role.READER}) {
            UserId user = new UserId("user-" + role.name().toLowerCase());
            account(user, Set.of(role), 9, true);
            assertEquals(DenialReason.ROLE_NOT_ALLOWED, policy.decideVerification(user).reason());
        }

        account(auditor, Set.of(Role.AUDITOR), 1, false);
        assertEquals(DenialReason.ACCOUNT_INACTIVE, policy.decideVerification(auditor).reason());
        assertEquals(DenialReason.UNKNOWN_ACCOUNT, policy.decideVerification(new UserId("nobody")).reason());
        assertEquals(DenialReason.UNKNOWN_ACCOUNT, policy.decideVerification(null).reason());
    }

    @Test
    void onlyAnActivePublisherMayPublish() {
        assertEquals(DenialReason.UNKNOWN_ACCOUNT, policy.decidePublication(OWNER).reason());

        account(OWNER, Set.of(Role.PUBLISHER), 1, true);
        assertTrue(policy.decidePublication(OWNER).allowed());

        for (Role role : new Role[] {Role.ADMIN, Role.READER, Role.AUDITOR}) {
            UserId user = new UserId("pub-" + role.name().toLowerCase());
            account(user, Set.of(role), 9, true);
            assertEquals(DenialReason.ROLE_NOT_ALLOWED, policy.decidePublication(user).reason());
        }

        account(OWNER, Set.of(Role.PUBLISHER), 1, false);
        assertEquals(DenialReason.ACCOUNT_INACTIVE, policy.decidePublication(OWNER).reason());
    }

    @Test
    void publishersSeeOwnedDocumentsAndCanManageTheirGrants() {
        account(OWNER, Set.of(Role.PUBLISHER), 2, true);

        assertEquals(List.of(catalog.find(doc).orElseThrow()), policy.listVisibleDocuments(OWNER));
        assertTrue(policy.mayListDocuments(OWNER));
        assertTrue(policy.mayManageGrants(OWNER, doc));
        assertTrue(policy.mayReceiveGrant(READER, doc));
    }

    @Test
    void readersSeeOnlyDocumentsWithAnActiveGrantAndEnoughClearance() {
        DocumentId other = DocumentId.random();
        catalog.add(new DocumentVersion(other, VersionId.random(), OWNER, DocumentFormat.PDF, 100,
                new Sha256Digest(new byte[32]), new ConfidentialityLevel(1), NOW));

        assertEquals(List.of(catalog.find(doc).orElseThrow()), policy.listVisibleDocuments(READER));
        assertFalse(policy.mayManageGrants(READER, doc));

        account(READER, Set.of(Role.READER), 1, true);
        assertTrue(policy.listVisibleDocuments(READER).isEmpty());
        assertFalse(policy.mayReceiveGrant(READER, doc));
    }

    @Test
    void insufficientClearanceIsRefused() {
        account(READER, Set.of(Role.READER), 1, true);

        assertDenied(DenialReason.CLEARANCE_TOO_LOW, READER, doc);
    }
}
