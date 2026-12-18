package com.doctrace.security.marking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.security.TestKeys;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyUnavailableException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MarkSecretsTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");

    @TempDir
    Path keysDir;

    private KeyService keys;
    private MarkSecrets secrets;

    @BeforeEach
    void setUp() {
        keys = TestKeys.keyService(keysDir);
        secrets = new MarkSecrets(keys);
    }

    private static DistributionRecord record(String recipient) {
        return DistributionRecord.start(DistributionId.random(), DocumentId.random(), VersionId.random(),
                new UserId(recipient), T0);
    }

    @Test
    void derivesA128BitTagAndThreeDistinctPositionsInsideThePage() {
        DerivedMarks marks = secrets.derive(record("reader-a"));

        assertTrue(marks.tagHex().matches("[0-9a-f]{32}"));
        assertEquals(MarkSecrets.POSITION_COUNT, marks.positions().size());
        assertEquals(MarkSecrets.POSITION_COUNT, new HashSet<>(marks.positions()).size());
        for (DerivedMarks.Point p : marks.positions()) {
            assertTrue(p.x() >= 0 && p.x() <= 1 && p.y() >= 0 && p.y() <= 1);
        }
    }

    @Test
    void theSameRecordAlwaysGivesTheSameValues() {
        DistributionRecord r = record("reader-a");

        assertEquals(secrets.derive(r), secrets.derive(r));
    }

    @Test
    void differentDistributionsGetDifferentTagsAndPositions() {
        DerivedMarks a = secrets.derive(record("reader-a"));
        DerivedMarks b = secrets.derive(record("reader-a"));

        assertNotEquals(a.tagHex(), b.tagHex());
        assertNotEquals(a.positions(), b.positions());
    }

    @Test
    void anotherKeyGivesOtherValues(@TempDir Path otherDir) {
        DistributionRecord r = record("reader-a");

        assertNotEquals(secrets.derive(r), new MarkSecrets(TestKeys.keyService(otherDir)).derive(r));
    }

    @Test
    void theTagMatchesOnlyItsOwnRecord() {
        DistributionRecord r = record("reader-a");
        String tag = secrets.derive(r).tagHex();
        String keyId = keys.currentMacKeyId();

        assertTrue(secrets.tagMatches(r, keyId, tag));
        assertFalse(secrets.tagMatches(r, keyId, "00000000000000000000000000000000"));
        assertFalse(secrets.tagMatches(r, keyId, null));

        DistributionRecord otherRecipient = new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), new UserId("reader-b"), r.issuedAt(), r.state(), r.stateChangedAt(), null, null);
        assertFalse(secrets.tagMatches(otherRecipient, keyId, tag));
    }

    @Test
    void anUnknownKeyIdIsReported() {
        DistributionRecord r = record("reader-a");

        assertThrows(KeyUnavailableException.class,
                () -> secrets.tagMatches(r, "retired-key", secrets.derive(r).tagHex()));
    }
}
