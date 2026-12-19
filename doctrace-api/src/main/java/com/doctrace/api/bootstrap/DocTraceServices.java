package com.doctrace.api.bootstrap;

import com.doctrace.api.capacity.JobGate;
import com.doctrace.api.capacity.UserQuota;
import com.doctrace.api.issue.IssueService;
import com.doctrace.api.issue.Marker;
import com.doctrace.api.publish.DevSkipScanner;
import com.doctrace.api.publish.MalwareScanner;
import com.doctrace.api.publish.PublicationService;
import com.doctrace.api.publish.UnavailableScanner;
import com.doctrace.api.verify.VerificationService;
import com.doctrace.core.store.AccessGrants;
import com.doctrace.core.store.AccountDirectory;
import com.doctrace.core.store.AuditLog;
import com.doctrace.core.store.DocumentCatalog;
import com.doctrace.core.store.memory.InMemoryAccessGrants;
import com.doctrace.core.store.memory.InMemoryAccountDirectory;
import com.doctrace.core.store.memory.InMemoryAuditLog;
import com.doctrace.core.store.memory.InMemoryDistributionRegistry;
import com.doctrace.core.store.memory.InMemoryDocumentCatalog;
import com.doctrace.core.store.memory.InMemoryEncryptedOriginalStore;
import com.doctrace.security.access.AccessPolicy;
import com.doctrace.security.crypto.DocumentCipher;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.marking.MarkSecrets;
import com.doctrace.security.proof.DistributionProofs;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.ThreadFactory;

/**
 * Everything the REST layer uses, wired once. Storage is in memory for now (decision 2).
 * If the keys cannot be loaded, the services report "not configured" (HTTP 503) instead of
 * running without encryption or proofs; quota and gate still work.
 */
public final class DocTraceServices implements AutoCloseable {

    private final AccountDirectory accounts = new InMemoryAccountDirectory();
    private final AccessGrants grants = new InMemoryAccessGrants();
    private final AuditLog auditLog = new InMemoryAuditLog();
    private final InMemoryDocumentCatalog catalog = new InMemoryDocumentCatalog();
    private final Clock clock;
    private final AccessPolicy accessPolicy;
    private final UserQuota quota;
    private final JobGate gate;
    private final boolean scanningSkipped;
    private final String unavailableReason;
    private final IssueService issue;
    private final VerificationService verification;
    private final PublicationService publication;

    private DocTraceServices(DocTraceConfig config, Clock clock, ThreadFactory threads) {
        this.clock = clock;
        this.quota = new UserQuota(clock);
        this.gate = JobGate.standard(threads);
        this.scanningSkipped = config.allowUnscannedUploads();
        MalwareScanner scanner = scanningSkipped ? new DevSkipScanner() : new UnavailableScanner();

        config.accountsFile().ifPresent(path -> AccountBootstrap.load(path).forEach(accounts::save));
        this.accessPolicy = new AccessPolicy(accounts, grants, catalog, clock);
        KeyService keys = null;
        String reason = null;
        try {
            keys = config.loadKeys();
        } catch (NotConfiguredException e) {
            reason = e.getMessage();
        }
        this.unavailableReason = reason;
        if (keys == null) {
            this.issue = null;
            this.verification = null;
            this.publication = null;
            return;
        }
        InMemoryEncryptedOriginalStore originals = new InMemoryEncryptedOriginalStore();
        InMemoryDistributionRegistry registry = new InMemoryDistributionRegistry();
        DocumentCipher cipher = new DocumentCipher(keys);
        DistributionProofs proofs = new DistributionProofs(keys);
        MarkSecrets markSecrets = new MarkSecrets(keys);
        this.issue = new IssueService(accessPolicy, originals, registry, auditLog, cipher, proofs, markSecrets,
                Marker.pdfWatermarker(), clock);
        this.verification = new VerificationService(accessPolicy, registry, proofs, markSecrets, auditLog, clock);
        this.publication = new PublicationService(accessPolicy, scanner, cipher, originals, catalog, auditLog, clock);
    }

    public static DocTraceServices build(DocTraceConfig config, Clock clock, ThreadFactory threads) {
        return new DocTraceServices(config, clock, threads);
    }

    public IssueService issue() {
        return require(issue);
    }

    public VerificationService verification() {
        return require(verification);
    }

    public PublicationService publication() {
        return require(publication);
    }

    public UserQuota quota() {
        return quota;
    }

    public JobGate gate() {
        return gate;
    }

    /** Server-configured account mappings. */
    public AccountDirectory accounts() {
        return accounts;
    }

    public AccessGrants grants() {
        return grants;
    }

    public DocumentCatalog catalog() {
        return catalog;
    }

    public AccessPolicy accessPolicy() {
        return accessPolicy;
    }

    public Clock clock() {
        return clock;
    }

    public AuditLog auditLog() {
        return auditLog;
    }

    public boolean scanningSkipped() {
        return scanningSkipped;
    }

    /** Why the services are not running, for the server log; empty when they are. */
    public Optional<String> unavailableReason() {
        return Optional.ofNullable(unavailableReason);
    }

    private <T> T require(T service) {
        if (service == null) {
            throw new NotConfiguredException("DocTrace services are not configured");
        }
        return service;
    }

    @Override
    public void close() {
        gate.close();
    }
}
