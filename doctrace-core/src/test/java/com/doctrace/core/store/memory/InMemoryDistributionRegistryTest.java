package com.doctrace.core.store.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.distribution.ProofTag;
import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.error.InvalidStateTransitionException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.Sha256Digest;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InMemoryDistributionRegistryTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");
    private static final ProofTag TAG = new ProofTag("test-key", new byte[32]);

    private InMemoryDistributionRegistry registry;
    private DistributionRecord start;

    @BeforeEach
    void setUp() {
        registry = new InMemoryDistributionRegistry();
        start = DistributionRecord.start(DistributionId.random(), DocumentId.random(), VersionId.random(),
                new UserId("reader-a"), T0);
    }

    private static AuthenticatedDistribution signed(DistributionRecord r) {
        return new AuthenticatedDistribution(r, TAG);
    }

    private static Sha256Digest sha(int firstByte) {
        byte[] b = new byte[32];
        b[0] = (byte) firstByte;
        return new Sha256Digest(b);
    }

    @Test
    void createsAndFindsANewDistribution() {
        registry.create(signed(start));

        assertEquals(start, registry.find(start.distributionId()).orElseThrow().record());
        assertTrue(registry.find(DistributionId.random()).isEmpty());
    }

    @Test
    void newDistributionsMustStartInPreparation() {
        DistributionRecord prepared = start.prepared(sha(1), T0);

        assertThrows(InvalidInputException.class, () -> registry.create(signed(prepared)));
    }

    @Test
    void refusesADuplicateId() {
        registry.create(signed(start));

        assertThrows(ConflictException.class, () -> registry.create(signed(start)));
    }

    @Test
    void updatesFollowingAllowedTransitions() {
        registry.create(signed(start));
        DistributionRecord prepared = start.prepared(sha(1), T0.plusSeconds(1));

        registry.update(DistributionState.IN_PREPARATION, signed(prepared));

        assertEquals(DistributionState.PREPARED, registry.find(start.distributionId()).orElseThrow().record().state());
    }

    @Test
    void refusesAStaleUpdate() {
        registry.create(signed(start));
        DistributionRecord prepared = start.prepared(sha(1), T0.plusSeconds(1));
        registry.update(DistributionState.IN_PREPARATION, signed(prepared));

        DistributionRecord failedFromStale = start.failed(FailureReason.MARKING_FAILED, T0.plusSeconds(2));
        assertThrows(ConflictException.class,
                () -> registry.update(DistributionState.IN_PREPARATION, signed(failedFromStale)));
        assertEquals(DistributionState.PREPARED, registry.find(start.distributionId()).orElseThrow().record().state());
    }

    @Test
    void refusesAForbiddenTransitionEvenWithTheRightExpectedState() {
        registry.create(signed(start));
        // Built by hand to bypass the record's own transition check.
        DistributionRecord jump = new DistributionRecord(start.distributionId(), start.documentId(),
                start.versionId(), start.recipient(), T0, DistributionState.EMITTED, T0, sha(1), null);

        assertThrows(InvalidStateTransitionException.class,
                () -> registry.update(DistributionState.IN_PREPARATION, signed(jump)));
    }

    @Test
    void refusesAChangeOfRecipient() {
        registry.create(signed(start));
        DistributionRecord otherRecipient = new DistributionRecord(start.distributionId(), start.documentId(),
                start.versionId(), new UserId("reader-b"), T0, DistributionState.PREPARED, T0, sha(1), null);

        assertThrows(ConflictException.class,
                () -> registry.update(DistributionState.IN_PREPARATION, signed(otherRecipient)));
    }

    @Test
    void refusesUpdatesOfUnknownDistributions() {
        DistributionRecord prepared = start.prepared(sha(1), T0);

        assertThrows(ConflictException.class,
                () -> registry.update(DistributionState.IN_PREPARATION, signed(prepared)));
    }

    @Test
    void findsDistributionsByFinalFingerprint() {
        registry.create(signed(start));
        registry.update(DistributionState.IN_PREPARATION, signed(start.prepared(sha(1), T0)));

        DistributionRecord other = DistributionRecord.start(DistributionId.random(), DocumentId.random(),
                VersionId.random(), new UserId("reader-b"), T0);
        registry.create(signed(other));

        List<AuthenticatedDistribution> found = registry.findByFinalSha256(sha(1));
        assertEquals(1, found.size());
        assertEquals(start.distributionId(), found.getFirst().record().distributionId());
        assertTrue(registry.findByFinalSha256(sha(2)).isEmpty());
        assertTrue(registry.findByFinalSha256(null).isEmpty());
    }

    @Test
    void onlyOneOfManyConcurrentUpdatesFromTheSameStateWins() throws Exception {
        registry.create(signed(start));
        int threads = 16;
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            Future<?>[] futures = new Future<?>[threads];
            for (int i = 0; i < threads; i++) {
                int n = i;
                futures[i] = pool.submit(() -> {
                    go.await();
                    try {
                        registry.update(DistributionState.IN_PREPARATION,
                                signed(start.prepared(sha(n), T0.plusSeconds(1))));
                        wins.incrementAndGet();
                    } catch (ConflictException expected) {
                        // lost the race
                    }
                    return null;
                });
            }
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, wins.get());
    }
}
