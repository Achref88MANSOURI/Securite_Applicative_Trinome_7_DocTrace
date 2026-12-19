package com.doctrace.core.store.memory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.audit.AuditEvent;
import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.audit.AuditOutcome;
import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.DocumentFormat;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.core.model.Sha256Digest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Catalogue, original store and audit log. The registry has its own test class. */
class InMemoryStoresTest {

    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    private static DocumentVersion version(DocumentId id) {
        return new DocumentVersion(id, VersionId.random(), new UserId("publisher-1"), DocumentFormat.PDF, 10,
                new Sha256Digest(new byte[32]), new ConfidentialityLevel(1), NOW);
    }

    @Test
    void catalogueFindsAddedDocumentsAndNeverReplacesThem() {
        InMemoryDocumentCatalog catalog = new InMemoryDocumentCatalog();
        DocumentId id = DocumentId.random();
        DocumentVersion first = version(id);

        catalog.add(first);

        assertEquals(first, catalog.find(id).orElseThrow());
        assertThrows(ConflictException.class, () -> catalog.add(version(id)));
        assertEquals(first, catalog.find(id).orElseThrow());
        assertEquals(List.of(first), catalog.findAll());
        assertTrue(catalog.find(DocumentId.random()).isEmpty());
        assertTrue(catalog.find(null).isEmpty());
    }

    @Test
    void originalStoreCopiesBytesAndRefusesOverwrite() {
        InMemoryEncryptedOriginalStore store = new InMemoryEncryptedOriginalStore();
        VersionId v = VersionId.random();
        byte[] ciphertext = {1, 2, 3};

        store.put(v, ciphertext);
        ciphertext[0] = 9;
        assertArrayEquals(new byte[] {1, 2, 3}, store.get(v).orElseThrow());

        store.get(v).orElseThrow()[1] = 9;
        assertArrayEquals(new byte[] {1, 2, 3}, store.get(v).orElseThrow());

        assertThrows(ConflictException.class, () -> store.put(v, new byte[] {4}));
        assertThrows(InvalidInputException.class, () -> store.put(VersionId.random(), new byte[0]));
        assertTrue(store.get(VersionId.random()).isEmpty());
    }

    @Test
    void auditLogIsAppendOnlyAndKeepsOrder() {
        InMemoryAuditLog log = new InMemoryAuditLog();
        AuditEvent a = event();
        AuditEvent b = event();

        log.append(a);
        log.append(b);

        List<AuditEvent> all = log.readAll();
        assertEquals(List.of(a, b), all);
        assertThrows(UnsupportedOperationException.class, () -> all.clear());
        assertThrows(UnsupportedOperationException.class, () -> all.set(0, b));
        assertEquals(2, log.readAll().size());
    }

    @Test
    void auditLogRefusesTheSameEventTwice() {
        InMemoryAuditLog log = new InMemoryAuditLog();
        AuditEvent a = event();
        log.append(a);

        assertThrows(ConflictException.class, () -> log.append(a));
        assertThrows(InvalidInputException.class, () -> log.append(null));
        assertEquals(1, log.readAll().size());
    }

    private static AuditEvent event() {
        return AuditEvent.of(NOW, AuditEventType.PUBLICATION, new UserId("publisher-1"), UUID.randomUUID(),
                AuditOutcome.SUCCESS, CorrelationId.random(), null);
    }
}
