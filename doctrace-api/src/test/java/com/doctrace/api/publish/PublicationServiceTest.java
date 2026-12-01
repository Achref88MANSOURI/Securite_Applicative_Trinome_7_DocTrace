package com.doctrace.api.publish;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.api.issue.IssueFixture;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import com.doctrace.security.crypto.Fingerprints;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SR-05 for publication: only a clean, admissible PDF from a PUBLISHER is stored, encrypted. */
class PublicationServiceTest {

    @TempDir
    Path keysDir;

    private IssueFixture f;

    @BeforeEach
    void setUp() {
        f = new IssueFixture(keysDir);
        f.accounts.save(new Account(IssueFixture.OWNER, EnumSet.of(Role.PUBLISHER), new ConfidentialityLevel(3), true));
    }

    private PublicationService service(MalwareScanner scanner) {
        return new PublicationService(f.policy, scanner, f.cipher, f.originals, f.catalog, f.audit, f.clock);
    }

    @Test
    void aCleanPdfIsStoredEncryptedAndCatalogued() {
        byte[] pdf = IssueFixture.pdf(2);

        PublicationService.Published p = service(content -> ScanResult.CLEAN).publish(IssueFixture.OWNER, pdf, 2);

        assertEquals(2, p.pages());
        assertEquals(Fingerprints.sha256(pdf), p.version().originalSha256());
        assertEquals(p.version(), f.catalog.find(p.version().documentId()).orElseThrow());
        byte[] stored = f.originals.get(p.version().versionId()).orElseThrow();
        assertArrayEquals(pdf, f.cipher.decrypt(p.version().documentId(), p.version().versionId(), stored));
        assertTrue(f.audit.readAll().stream().anyMatch(e -> e.type() == AuditEventType.PUBLICATION
                && e.outcome() == AuditOutcome.SUCCESS && e.detail() == null));
    }

    @Test
    void anInfectedFileIsRefusedAndNotStored() {
        FileRejectedException e = assertThrows(FileRejectedException.class,
                () -> service(content -> ScanResult.INFECTED).publish(IssueFixture.OWNER, IssueFixture.pdf(1), 2));

        assertEquals("MALWARE_DETECTED", e.reasonCode());
        assertTrue(f.audit.readAll().stream().anyMatch(ev -> "MALWARE_DETECTED".equals(ev.detail())));
    }

    @Test
    void anUnavailableOrCrashingScannerRefusesTheFile() {
        assertThrows(ScannerUnavailableException.class,
                () -> service(new UnavailableScanner()).publish(IssueFixture.OWNER, IssueFixture.pdf(1), 2));
        assertThrows(ScannerUnavailableException.class, () -> service(content -> {
            throw new IllegalStateException("clamd socket closed");
        }).publish(IssueFixture.OWNER, IssueFixture.pdf(1), 2));
    }

    @Test
    void theDevScannerIsMarkedInTheAuditLog() {
        service(new DevSkipScanner()).publish(IssueFixture.OWNER, IssueFixture.pdf(1), 2);

        assertTrue(f.audit.readAll().stream().anyMatch(e -> e.type() == AuditEventType.PUBLICATION
                && "SCAN_SKIPPED_DEV".equals(e.detail())));
    }

    @Test
    void onlyAPublisherMayPublish() {
        assertThrows(PublicationRefusedException.class,
                () -> service(content -> ScanResult.CLEAN).publish(IssueFixture.READER, IssueFixture.pdf(1), 2));

        assertEquals("ROLE_NOT_ALLOWED", f.audit.last().detail());
    }

    @Test
    void theFileIsAdmittedBeforeItIsScanned() {
        boolean[] scanned = {false};
        FileRejectedException e = assertThrows(FileRejectedException.class,
                () -> service(content -> {
                    scanned[0] = true;
                    return ScanResult.CLEAN;
                }).publish(IssueFixture.OWNER, "not a pdf".getBytes(), 2));

        assertEquals("NOT_A_PDF", e.reasonCode());
        assertTrue(!scanned[0]);
    }

    @Test
    void anInvalidClassificationIsRefused() {
        assertThrows(InvalidInputException.class,
                () -> service(content -> ScanResult.CLEAN).publish(IssueFixture.OWNER, IssueFixture.pdf(1), 0));
        assertNull(f.audit.readAll().stream().filter(e -> e.type() == AuditEventType.PUBLICATION)
                .findFirst().orElse(null));
    }
}
