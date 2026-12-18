package com.doctrace.core.distribution;

import static com.doctrace.core.distribution.DistributionState.EMISSION_ATTEMPTED;
import static com.doctrace.core.distribution.DistributionState.EMITTED;
import static com.doctrace.core.distribution.DistributionState.FAILED;
import static com.doctrace.core.distribution.DistributionState.IN_PREPARATION;
import static com.doctrace.core.distribution.DistributionState.PREPARED;
import static com.doctrace.core.distribution.DistributionState.SERVER_COMPLETED;
import static com.doctrace.core.distribution.DistributionState.UNDETERMINED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DistributionStateTest {

    /** The approved transition table, written out independently of the enum. */
    private static final Set<String> ALLOWED = Set.of(
            "IN_PREPARATION->PREPARED",
            "IN_PREPARATION->FAILED",
            "PREPARED->EMISSION_ATTEMPTED",
            "PREPARED->FAILED",
            "EMISSION_ATTEMPTED->EMITTED",
            "EMISSION_ATTEMPTED->UNDETERMINED",
            "EMITTED->SERVER_COMPLETED",
            "EMITTED->UNDETERMINED");

    static Stream<Arguments> everyPairOfStates() {
        return Arrays.stream(DistributionState.values())
                .flatMap(from -> Arrays.stream(DistributionState.values()).map(to -> Arguments.of(from, to)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("everyPairOfStates")
    void onlyApprovedTransitionsAreAllowed(DistributionState from, DistributionState to) {
        assertEquals(ALLOWED.contains(from + "->" + to), from.canMoveTo(to));
    }

    @Test
    void terminalStatesAreExactlyCompletedFailedAndUndetermined() {
        Set<DistributionState> terminal = EnumSet.noneOf(DistributionState.class);
        for (DistributionState s : DistributionState.values()) {
            if (s.isTerminal()) {
                terminal.add(s);
            }
        }
        assertEquals(EnumSet.of(SERVER_COMPLETED, FAILED, UNDETERMINED), terminal);
    }

    @Test
    void noStateCanMoveToItself() {
        for (DistributionState s : DistributionState.values()) {
            assertFalse(s.canMoveTo(s), s.name());
        }
    }

    @Test
    void failedIsUnreachableOnceBytesMayHaveLeft() {
        for (DistributionState s : DistributionState.values()) {
            if (s.mayHaveSentBytes()) {
                assertFalse(s.canMoveTo(FAILED), s.name());
            }
        }
    }

    @Test
    void failedNeverCountsAsHavingSentBytes() {
        assertFalse(FAILED.mayHaveSentBytes());
        assertEquals(EnumSet.of(EMISSION_ATTEMPTED, EMITTED, SERVER_COMPLETED, UNDETERMINED),
                EnumSet.copyOf(Arrays.stream(DistributionState.values())
                        .filter(DistributionState::mayHaveSentBytes).toList()));
    }

    @Test
    void finalFingerprintIsRequiredFromPreparedOnwardsExceptFailed() {
        assertEquals(EnumSet.of(PREPARED, EMISSION_ATTEMPTED, EMITTED, SERVER_COMPLETED, UNDETERMINED),
                EnumSet.copyOf(Arrays.stream(DistributionState.values())
                        .filter(DistributionState::requiresFinalFingerprint).toList()));
        assertFalse(IN_PREPARATION.requiresFinalFingerprint());
    }
}
