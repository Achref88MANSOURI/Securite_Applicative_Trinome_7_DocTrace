package com.doctrace.security.access;

import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class DocumentAccessPolicyTest {
    private static final Instant NOW = Instant.parse("2026-11-28T00:00:00Z");
    private final DocumentAccessPolicy policy = new DocumentAccessPolicy(Clock.fixed(NOW, ZoneOffset.UTC));
    private static DocumentGrant readAndIssue(Instant expiry) {
        return new DocumentGrant(Set.of(DocumentAction.READ_COPY, DocumentAction.ISSUE_COPY), expiry);
    }
    private final DocumentAcl doc = new DocumentAcl("doc-1", "pub-1", Map.of("reader-1", readAndIssue(null)), true, 0);
    private static Actor actor(String subject, Role... roles) { return new Actor(subject, Set.of(roles), true, 0); }

    @Test void eligibleReaderCanReadAndRequestMarkedCopy() {
        assertTrue(policy.allowed(actor("reader-1", Role.READER), doc, DocumentAction.READ_COPY));
        assertTrue(policy.allowed(actor("reader-1", Role.READER), doc, DocumentAction.ISSUE_COPY));
    }
    @Test void unauthorizedReaderCannotReadOrIssueEvenWithSameRole() {
        assertFalse(policy.allowed(actor("reader-2", Role.READER), doc, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("reader-2", Role.READER), doc, DocumentAction.ISSUE_COPY));
    }
    @Test void ownerMayManageAndPublishOnlyOwnDocument() {
        assertTrue(policy.allowed(actor("pub-1", Role.PUBLISHER), doc, DocumentAction.MANAGE_ACL));
        assertTrue(policy.allowed(actor("pub-1", Role.PUBLISHER), doc, DocumentAction.PUBLISH_VERSION));
        assertFalse(policy.allowed(actor("pub-2", Role.PUBLISHER), doc, DocumentAction.MANAGE_ACL));
        assertFalse(policy.allowed(actor("reader-1", Role.READER), doc, DocumentAction.MANAGE_ACL));
    }
    @Test void adminAndAuditorDoNotInheritContentRights() {
        assertFalse(policy.allowed(actor("admin", Role.ADMIN), doc, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("auditor", Role.AUDITOR), doc, DocumentAction.ISSUE_COPY));
    }
    @Test void inactiveAccountOrDocumentDeniesEveryone() {
        assertFalse(policy.allowed(new Actor("reader-1", Set.of(Role.READER), false, 9), doc, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("reader-1", Role.READER),
                new DocumentAcl("doc-1", "pub-1", doc.readerGrants(), false, 0), DocumentAction.READ_COPY));
    }
    @Test void individualGrantExpirationIsBoundaryChecked() {
        var expired = new DocumentAcl("doc-1", "pub-1", Map.of("reader-1", readAndIssue(NOW)), true, 0);
        var valid = new DocumentAcl("doc-1", "pub-1", Map.of("reader-1", readAndIssue(NOW.plusSeconds(1))), true, 0);
        assertFalse(policy.allowed(actor("reader-1", Role.READER), expired, DocumentAction.READ_COPY));
        assertTrue(policy.allowed(actor("reader-1", Role.READER), valid, DocumentAction.READ_COPY));
    }
    @Test void revokingOneReaderDoesNotRevokeAnother() {
        var acl = new DocumentAcl("doc-1", "pub-1", Map.of("reader-2", readAndIssue(null)), true, 0);
        assertFalse(policy.allowed(actor("reader-1", Role.READER), acl, DocumentAction.READ_COPY));
        assertTrue(policy.allowed(actor("reader-2", Role.READER), acl, DocumentAction.ISSUE_COPY));
    }
    @Test void grantDistinguishesReadFromIssue() {
        var acl = new DocumentAcl("doc-1", "pub-1", Map.of("reader-1",
                new DocumentGrant(Set.of(DocumentAction.READ_COPY), null)), true, 0);
        assertTrue(policy.allowed(actor("reader-1", Role.READER), acl, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("reader-1", Role.READER), acl, DocumentAction.ISSUE_COPY));
    }
    @Test void clearanceRequiredRegardlessOfRole() {
        var classified = new DocumentAcl("doc-1", "pub-1", doc.readerGrants(), true, 3);
        assertFalse(policy.allowed(actor("reader-1", Role.READER), classified, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("pub-1", Role.PUBLISHER), classified, DocumentAction.MANAGE_ACL));
        assertTrue(policy.allowed(new Actor("reader-1", Set.of(Role.READER), true, 3), classified, DocumentAction.ISSUE_COPY));
    }
    @Test void snapshotsAreImmutableAndInvalidGrantsAreRejected() {
        var roles = new HashSet<Role>(Set.of(Role.READER));
        var account = new Actor("reader-1", roles, true, 0);
        roles.clear();
        assertTrue(account.has(Role.READER));
        assertThrows(UnsupportedOperationException.class, () -> account.roles().clear());
        var grants = new HashMap<>(Map.of("reader-1", readAndIssue(null)));
        var acl = new DocumentAcl("x", "o", grants, true, 0);
        grants.clear();
        assertTrue(acl.readerGrants().containsKey("reader-1"));
        assertThrows(UnsupportedOperationException.class, () -> acl.readerGrants().clear());
        assertThrows(IllegalArgumentException.class, () -> new DocumentGrant(Set.of(DocumentAction.MANAGE_ACL), null));
        assertThrows(IllegalArgumentException.class, () -> new DocumentAcl("x", "o", Map.of(), true, -1));
    }
    @Test void nullInputsFailClosed() {
        assertFalse(policy.allowed(null, doc, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("reader-1", Role.READER), null, DocumentAction.READ_COPY));
        assertFalse(policy.allowed(actor("reader-1", Role.READER), doc, null));
    }
}
