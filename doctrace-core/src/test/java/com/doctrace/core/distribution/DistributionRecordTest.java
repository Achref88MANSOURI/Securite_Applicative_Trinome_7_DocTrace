package com.doctrace.core.distribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.error.InvalidStateTransitionException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.Sha256Digest;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DistributionRecordTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");
    private static final Sha256Digest FINAL = new Sha256Digest(new byte[32]);

    private static DistributionRecord fresh() {
        return DistributionRecord.start(DistributionId.random(), DocumentId.random(), VersionId.random(),
                new UserId("reader-a"), T0);
    }

    @Test
    void startsInPreparationWithoutFingerprintOrReason() {
        DistributionRecord r = fresh();

        assertEquals(DistributionState.IN_PREPARATION, r.state());
        assertEquals(T0, r.stateChangedAt());
        assertNull(r.finalSha256());
        assertNull(r.failureReason());
    }

    @Test
    void happyPathReachesServerCompletedAndKeepsIdentity() {
        DistributionRecord start = fresh();
        DistributionRecord done = start
                .prepared(FINAL, T0.plusSeconds(1))
                .emissionAttempted(T0.plusSeconds(2))
                .emitted(T0.plusSeconds(3))
                .serverCompleted(T0.plusSeconds(4));

        assertEquals(DistributionState.SERVER_COMPLETED, done.state());
        assertEquals(FINAL, done.finalSha256());
        assertEquals(T0.plusSeconds(4), done.stateChangedAt());
        assertTrue(start.sameDistributionAs(done));
    }

    @Test
    void transitionsReturnNewRecordsAndLeaveTheOriginalUnchanged() {
        DistributionRecord start = fresh();
        start.prepared(FINAL, T0.plusSeconds(1));

        assertEquals(DistributionState.IN_PREPARATION, start.state());
    }

    @Test
    void failureFromPreparationCarriesItsReason() {
        DistributionRecord failed = fresh().failed(FailureReason.MARKING_FAILED, T0.plusSeconds(1));

        assertEquals(DistributionState.FAILED, failed.state());
        assertEquals(FailureReason.MARKING_FAILED, failed.failureReason());
        assertNull(failed.finalSha256());
    }

    @Test
    void failureAfterPreparedKeepsTheFingerprint() {
        DistributionRecord failed = fresh()
                .prepared(FINAL, T0.plusSeconds(1))
                .failed(FailureReason.ACCESS_REVOKED_BEFORE_DELIVERY, T0.plusSeconds(2));

        assertEquals(FINAL, failed.finalSha256());
    }

    @Test
    void cannotFailOnceEmissionWasAttempted() {
        DistributionRecord attempted = fresh().prepared(FINAL, T0.plusSeconds(1)).emissionAttempted(T0.plusSeconds(2));

        InvalidStateTransitionException e = assertThrows(InvalidStateTransitionException.class,
                () -> attempted.failed(FailureReason.MARKING_FAILED, T0.plusSeconds(3)));
        assertEquals(DistributionState.EMISSION_ATTEMPTED, e.from());
        assertEquals(DistributionState.FAILED, e.to());
    }

    @Test
    void interruptionLeadsToUndetermined() {
        DistributionRecord emitted = fresh().prepared(FINAL, T0.plusSeconds(1))
                .emissionAttempted(T0.plusSeconds(2)).emitted(T0.plusSeconds(3));

        assertEquals(DistributionState.UNDETERMINED, emitted.undetermined(T0.plusSeconds(4)).state());
    }

    @Test
    void cannotSkipPreparedOrLeaveATerminalState() {
        DistributionRecord start = fresh();
        assertThrows(InvalidStateTransitionException.class, () -> start.emissionAttempted(T0.plusSeconds(1)));

        DistributionRecord failed = start.failed(FailureReason.MARKING_FAILED, T0.plusSeconds(1));
        assertThrows(InvalidStateTransitionException.class, () -> failed.prepared(FINAL, T0.plusSeconds(2)));
    }

    @Test
    void timeCannotGoBackwards() {
        DistributionRecord prepared = fresh().prepared(FINAL, T0.plusSeconds(5));

        assertThrows(InvalidInputException.class, () -> prepared.emissionAttempted(T0.plusSeconds(4)));
    }

    @Test
    void preparedNeedsAFingerprintAndFailedNeedsAReason() {
        DistributionRecord start = fresh();

        assertThrows(InvalidInputException.class, () -> start.prepared(null, T0));
        assertThrows(InvalidInputException.class, () -> start.failed(null, T0));
    }

    @Test
    void constructorRejectsInconsistentRecords() {
        DistributionRecord r = fresh();

        // PREPARED without fingerprint
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), r.recipient(), T0, DistributionState.PREPARED, T0, null, null));
        // IN_PREPARATION with fingerprint
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), r.recipient(), T0, DistributionState.IN_PREPARATION, T0, FINAL, null));
        // reason on a non-failed state
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), r.recipient(), T0, DistributionState.PREPARED, T0, FINAL, FailureReason.MARKING_FAILED));
        // FAILED without reason
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), r.recipient(), T0, DistributionState.FAILED, T0, null, null));
        // state changed before issue
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), r.recipient(), T0, DistributionState.IN_PREPARATION, T0.minusSeconds(1), null, null));
        // missing recipient
        assertThrows(InvalidInputException.class, () -> new DistributionRecord(r.distributionId(), r.documentId(),
                r.versionId(), null, T0, DistributionState.IN_PREPARATION, T0, null, null));
    }

    @Test
    void timestampsAreRoundedDownToTheMillisecond() {
        Instant precise = Instant.parse("2026-11-28T10:00:00.123456789Z");
        DistributionRecord r = DistributionRecord.start(DistributionId.random(), DocumentId.random(),
                VersionId.random(), new UserId("reader-a"), precise);

        assertEquals(Instant.parse("2026-11-28T10:00:00.123Z"), r.issuedAt());
        assertEquals(Instant.parse("2026-11-28T10:00:00.123Z"), r.stateChangedAt());

        DistributionRecord prepared = r.prepared(FINAL, precise.plusNanos(999_999));
        assertEquals(Instant.parse("2026-11-28T10:00:00.124Z"), prepared.stateChangedAt());
    }

    @Test
    void aTransitionWithinTheSameMillisecondIsAllowed() {
        Instant t = Instant.parse("2026-11-28T10:00:00.500900Z");
        DistributionRecord r = DistributionRecord.start(DistributionId.random(), DocumentId.random(),
                VersionId.random(), new UserId("reader-a"), t);

        assertEquals(DistributionState.PREPARED, r.prepared(FINAL, t.minusNanos(500_000)).state());
    }

    @Test
    void differentCopiesAreNotTheSameDistribution() {
        assertFalse(fresh().sameDistributionAs(fresh()));
        assertFalse(fresh().sameDistributionAs(null));
    }
}
