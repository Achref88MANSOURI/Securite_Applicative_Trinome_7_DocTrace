package com.doctrace.api.issue;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.id.DistributionId;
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
import com.doctrace.core.store.AuditLog;
import com.doctrace.core.store.DistributionRegistry;
import com.doctrace.core.store.EncryptedOriginalStore;
import com.doctrace.core.store.memory.InMemoryAccessGrants;
import com.doctrace.core.store.memory.InMemoryAccountDirectory;
import com.doctrace.core.store.memory.InMemoryAuditLog;
import com.doctrace.core.store.memory.InMemoryDistributionRegistry;
import com.doctrace.core.store.memory.InMemoryDocumentCatalog;
import com.doctrace.security.access.AccessPolicy;
import com.doctrace.security.crypto.DocumentCipher;
import com.doctrace.security.crypto.Fingerprints;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyStoreLoader;
import com.doctrace.security.keys.KeyStoreSettings;
import com.doctrace.security.marking.MarkSecrets;
import com.doctrace.security.proof.DistributionProofs;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.crypto.spec.SecretKeySpec;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

/**
 * The real issue pipeline wired with in-memory stores, throwaway keys written to a
 * temporary folder, and stores that can be told to fail.
 */
public final class IssueFixture {

    public static final UserId OWNER = new UserId("publisher-1");
    public static final UserId READER = new UserId("reader-a");
    public static final UserId READER_B = new UserId("reader-b");

    public final TestClock clock = new TestClock(Instant.parse("2026-11-28T10:00:00.123456789Z"));
    public final InMemoryAccountDirectory accounts = new InMemoryAccountDirectory();
    public final InMemoryAccessGrants grants = new InMemoryAccessGrants();
    public final InMemoryDocumentCatalog catalog = new InMemoryDocumentCatalog();
    public final ReplaceableOriginals originals = new ReplaceableOriginals();
    public final FaultyRegistry registry = new FaultyRegistry();
    public final FaultyAuditLog audit = new FaultyAuditLog();
    public final KeyService keys;
    public final DocumentCipher cipher;
    public final DistributionProofs proofs;
    public final MarkSecrets markSecrets;
    public final AccessPolicy policy;

    public IssueFixture(Path keysDir) {
        keys = throwawayKeys(keysDir);
        cipher = new DocumentCipher(keys);
        proofs = new DistributionProofs(keys);
        markSecrets = new MarkSecrets(keys);
        policy = new AccessPolicy(accounts, grants, catalog, clock);
        accounts.save(new Account(READER, EnumSet.of(Role.READER), new ConfidentialityLevel(2), true));
        accounts.save(new Account(READER_B, EnumSet.of(Role.READER), new ConfidentialityLevel(2), true));
    }

    public IssueService service() {
        return service(Marker.pdfWatermarker());
    }

    public IssueService service(Marker marker) {
        return new IssueService(policy, originals, registry, audit, cipher, proofs, markSecrets, marker, clock);
    }

    /** Encrypts and stores a PDF, adds it to the catalogue at classification 2. */
    public DocumentVersion publish(byte[] pdf) {
        DocumentId documentId = DocumentId.random();
        VersionId versionId = VersionId.random();
        originals.put(versionId, cipher.encrypt(documentId, versionId, pdf));
        DocumentVersion version = new DocumentVersion(documentId, versionId, OWNER, DocumentFormat.PDF, pdf.length,
                Fingerprints.sha256(pdf), new ConfidentialityLevel(2), clock.instant());
        catalog.add(version);
        return version;
    }

    public AccessGrant grant(DocumentVersion doc, UserId user) {
        AccessGrant grant = AccessGrant.of(doc.documentId(), user, clock.instant().minusSeconds(60), null);
        grants.add(grant);
        return grant;
    }

    // ------------------------------------------------------------------ test PDFs

    public static byte[] pdf(int pages) {
        return pdf(pages, false);
    }

    /** With {@code losslessImage}, page 1 also holds a 200x200 lossless image (eligible for steganography). */
    public static byte[] pdf(int pages, boolean losslessImage) {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 12);
                    cs.newLineAtOffset(72, 700);
                    cs.showText("Payroll 2026, page " + i);
                    cs.endText();
                    if (losslessImage && i == 1) {
                        BufferedImage img = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
                        cs.drawImage(LosslessFactory.createFromImage(doc, img), 72, 300, 100, 100);
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ keys

    private static KeyService throwawayKeys(Path dir) {
        try {
            SecureRandom random = new SecureRandom();
            char[] password = "throwaway-test-password".toCharArray();
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, password);
            for (String alias : List.of("kek-test", "hmac-test")) {
                byte[] raw = new byte[32];
                random.nextBytes(raw);
                store.setEntry(alias, new KeyStore.SecretKeyEntry(new SecretKeySpec(raw, "AES")),
                        new KeyStore.PasswordProtection(password));
            }
            Path file = dir.resolve("keys.p12").toAbsolutePath();
            try (OutputStream out = Files.newOutputStream(file)) {
                store.store(out, password);
            }
            return KeyStoreLoader.load(new KeyStoreSettings(file, password, "kek-test", "hmac-test"));
        } catch (Exception e) {
            throw new IllegalStateException("Could not create test keys", e);
        }
    }

    // ------------------------------------------------------------------ test doubles

    /** A clock that moves forward 1.234567 ms at every reading, so timestamps carry sub-ms digits. */
    public static final class TestClock extends Clock {

        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        @Override
        public synchronized Instant instant() {
            Instant current = now;
            now = now.plusNanos(1_234_567);
            return current;
        }

        public synchronized void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    /** Original store whose content tests can replace, to simulate tampering at rest. */
    public static final class ReplaceableOriginals implements EncryptedOriginalStore {

        private final ConcurrentHashMap<VersionId, byte[]> blobs = new ConcurrentHashMap<>();

        @Override
        public void put(VersionId versionId, byte[] ciphertext) {
            blobs.put(versionId, ciphertext.clone());
        }

        @Override
        public Optional<byte[]> get(VersionId versionId) {
            byte[] b = blobs.get(versionId);
            return b == null ? Optional.empty() : Optional.of(b.clone());
        }

        public void flipByte(VersionId versionId, int index) {
            blobs.get(versionId)[index] ^= 1;
        }

        public void remove(VersionId versionId) {
            blobs.remove(versionId);
        }
    }

    /** Registry that keeps every saved version and can fail on demand. */
    public static final class FaultyRegistry implements DistributionRegistry {

        private final InMemoryDistributionRegistry delegate = new InMemoryDistributionRegistry();
        public final List<AuthenticatedDistribution> history = new ArrayList<>();
        public final List<DistributionId> created = new ArrayList<>();
        public final Set<DistributionState> failUpdatesTo = EnumSet.noneOf(DistributionState.class);
        public boolean failCreate;

        @Override
        public synchronized void create(AuthenticatedDistribution distribution) {
            if (failCreate) {
                throw new IllegalStateException("registry unavailable");
            }
            delegate.create(distribution);
            history.add(distribution);
            created.add(distribution.record().distributionId());
        }

        @Override
        public synchronized void update(DistributionState expectedCurrent, AuthenticatedDistribution next) {
            if (failUpdatesTo.contains(next.record().state())) {
                throw new IllegalStateException("registry unavailable");
            }
            delegate.update(expectedCurrent, next);
            history.add(next);
        }

        @Override
        public Optional<AuthenticatedDistribution> find(DistributionId distributionId) {
            return delegate.find(distributionId);
        }

        @Override
        public List<AuthenticatedDistribution> findByFinalSha256(Sha256Digest finalSha256) {
            return delegate.findByFinalSha256(finalSha256);
        }

        public DistributionState stateOf(DistributionId id) {
            return delegate.find(id).orElseThrow().record().state();
        }
    }

    /** Audit log that can refuse chosen events. */
    public static final class FaultyAuditLog implements AuditLog {

        private final InMemoryAuditLog delegate = new InMemoryAuditLog();
        public Predicate<AuditEvent> failWhen = e -> false;

        @Override
        public void append(AuditEvent event) {
            if (failWhen.test(event)) {
                throw new IllegalStateException("audit log unavailable");
            }
            delegate.append(event);
        }

        @Override
        public List<AuditEvent> readAll() {
            return delegate.readAll();
        }

        public AuditEvent last() {
            List<AuditEvent> all = readAll();
            return all.getLast();
        }
    }
}
