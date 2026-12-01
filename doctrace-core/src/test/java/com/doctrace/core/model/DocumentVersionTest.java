package com.doctrace.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DocumentVersionTest {

    private static final Sha256Digest SHA = new Sha256Digest(new byte[32]);
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");
    private static final ConfidentialityLevel LEVEL = new ConfidentialityLevel(2);

    private static DocumentVersion withSize(long size) {
        return new DocumentVersion(DocumentId.random(), VersionId.random(), new UserId("publisher-1"),
                DocumentFormat.PDF, size, SHA, LEVEL, NOW);
    }

    @Test
    void acceptsSizesUpToFiftyMillionBytes() {
        assertEquals(1, withSize(1).sizeBytes());
        assertEquals(50_000_000L, withSize(DocTraceLimits.MAX_DOCUMENT_BYTES).sizeBytes());
    }

    @Test
    void rejectsEmptyAndOversizedFiles() {
        assertThrows(InvalidInputException.class, () -> withSize(0));
        assertThrows(InvalidInputException.class, () -> withSize(DocTraceLimits.MAX_DOCUMENT_BYTES + 1));
    }

    @Test
    void rejectsMissingFields() {
        assertThrows(InvalidInputException.class, () -> new DocumentVersion(null, VersionId.random(),
                new UserId("p"), DocumentFormat.PDF, 1, SHA, LEVEL, NOW));
        assertThrows(InvalidInputException.class, () -> new DocumentVersion(DocumentId.random(), VersionId.random(),
                new UserId("p"), DocumentFormat.PDF, 1, null, LEVEL, NOW));
        assertThrows(InvalidInputException.class, () -> new DocumentVersion(DocumentId.random(), VersionId.random(),
                null, DocumentFormat.PDF, 1, SHA, LEVEL, NOW));
        assertThrows(InvalidInputException.class, () -> new DocumentVersion(DocumentId.random(), VersionId.random(),
                new UserId("p"), DocumentFormat.PDF, 1, SHA, null, NOW));
    }

    @Test
    void pdfIsTheOnlyAdmittedFormat() {
        assertEquals(1, DocumentFormat.values().length);
        assertEquals("application/pdf", DocumentFormat.PDF.mediaType());
    }
}
