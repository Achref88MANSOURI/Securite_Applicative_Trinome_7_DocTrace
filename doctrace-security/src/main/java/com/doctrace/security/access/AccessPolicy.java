package com.doctrace.security.access;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Role;
import com.doctrace.core.store.AccessGrants;
import com.doctrace.core.store.AccountDirectory;
import com.doctrace.core.store.DocumentCatalog;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Server-side access decisions (SR-03, SR-04, spec 5.7). Everything is refused unless
 * every condition holds; every call reads accounts, grants and the catalogue afresh, so
 * a revocation takes effect on the next check.
 *
 * <p>Download rule: the document exists; the account exists and is active; it has the
 * READER or PUBLISHER role; it holds an active grant for this document; its clearance
 * covers the document's classification. Owners need a grant too: owning a document
 * gives no implicit download right. ADMIN and AUDITOR never download (matrix 1.2).
 */
public final class AccessPolicy {

    private static final Set<Role> DOWNLOAD_ROLES = Set.of(Role.READER, Role.PUBLISHER);

    private final AccountDirectory accounts;
    private final AccessGrants grants;
    private final DocumentCatalog catalog;
    private final Clock clock;

    public AccessPolicy(AccountDirectory accounts, AccessGrants grants, DocumentCatalog catalog, Clock clock) {
        if (accounts == null || grants == null || catalog == null || clock == null) {
            throw new InvalidInputException("accounts, grants, catalog and clock are required");
        }
        this.accounts = accounts;
        this.grants = grants;
        this.catalog = catalog;
        this.clock = clock;
    }

    /**
     * Verification of a suspect file (BF-11): an active account with the AUDITOR role.
     * Authorization per investigation file (SR-03) comes with the investigation feature.
     * An allowed decision carries no document.
     */
    public AccessDecision decideVerification(UserId caller) {
        return decideRole(caller, Role.AUDITOR);
    }

    /** Publication of a new document (BF-04): an active account with the PUBLISHER role. */
    public AccessDecision decidePublication(UserId caller) {
        return decideRole(caller, Role.PUBLISHER);
    }

    private AccessDecision decideRole(UserId caller, Role required) {
        Optional<Account> account = caller == null ? Optional.empty() : accounts.find(caller);
        if (account.isEmpty()) {
            return AccessDecision.deny(DenialReason.UNKNOWN_ACCOUNT);
        }
        if (!account.get().active()) {
            return AccessDecision.deny(DenialReason.ACCOUNT_INACTIVE);
        }
        if (!account.get().hasRole(required)) {
            return AccessDecision.deny(DenialReason.ROLE_NOT_ALLOWED);
        }
        return AccessDecision.allow(null);
    }

    public AccessDecision decideDownload(UserId caller, DocumentId documentId) {
        if (caller == null || documentId == null) {
            return AccessDecision.deny(DenialReason.UNKNOWN_ACCOUNT);
        }
        Optional<DocumentVersion> document = catalog.find(documentId);
        if (document.isEmpty()) {
            return AccessDecision.deny(DenialReason.UNKNOWN_DOCUMENT);
        }
        Optional<Account> account = accounts.find(caller);
        if (account.isEmpty()) {
            return AccessDecision.deny(DenialReason.UNKNOWN_ACCOUNT);
        }
        if (!account.get().active()) {
            return AccessDecision.deny(DenialReason.ACCOUNT_INACTIVE);
        }
        if (account.get().roles().stream().noneMatch(DOWNLOAD_ROLES::contains)) {
            return AccessDecision.deny(DenialReason.ROLE_NOT_ALLOWED);
        }
        Instant now = clock.instant();
        boolean granted = grants.find(documentId, caller).stream().anyMatch(g -> g.isActiveAt(now));
        if (!granted) {
            return AccessDecision.deny(DenialReason.NO_ACTIVE_GRANT);
        }
        if (!account.get().clearance().covers(document.get().classification())) {
            return AccessDecision.deny(DenialReason.CLEARANCE_TOO_LOW);
        }
        return AccessDecision.allow(document.get());
    }

    /** Whether the account may see its document catalogue. */
    public boolean mayListDocuments(UserId caller) {
        Optional<Account> account = caller == null ? Optional.empty() : accounts.find(caller);
        return account.filter(Account::active)
                .map(a -> a.hasRole(Role.PUBLISHER) || a.hasRole(Role.READER))
                .orElse(false);
    }

    /**
     * Owned documents are visible to their publisher for access management. Other documents
     * are visible only when the caller can currently download them.
     */
    public List<DocumentVersion> listVisibleDocuments(UserId caller) {
        if (!mayListDocuments(caller)) {
            return List.of();
        }
        return catalog.findAll().stream()
                .filter(document -> document.owner().equals(caller)
                        || decideDownload(caller, document.documentId()).allowed())
                .sorted(Comparator.comparing(DocumentVersion::publishedAt).reversed())
                .toList();
    }

    /** Only an active publisher who owns the document may manage its grants. */
    public boolean mayManageGrants(UserId caller, DocumentId documentId) {
        if (caller == null || documentId == null) {
            return false;
        }
        Optional<Account> account = accounts.find(caller);
        Optional<DocumentVersion> document = catalog.find(documentId);
        return account.filter(Account::active).map(a -> a.hasRole(Role.PUBLISHER)).orElse(false)
                && document.map(d -> d.owner().equals(caller)).orElse(false);
    }

    /** A grant can be issued only to an active reader/publisher whose clearance covers the document. */
    public boolean mayReceiveGrant(UserId grantee, DocumentId documentId) {
        if (grantee == null || documentId == null) {
            return false;
        }
        Optional<Account> account = accounts.find(grantee);
        Optional<DocumentVersion> document = catalog.find(documentId);
        return account.filter(Account::active)
                .filter(a -> a.roles().stream().anyMatch(DOWNLOAD_ROLES::contains))
                .flatMap(a -> document.filter(d -> a.clearance().covers(d.classification())))
                .isPresent();
    }
}
