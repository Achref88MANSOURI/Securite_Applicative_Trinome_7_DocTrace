package com.doctrace.core.distribution;

import java.util.Set;

/**
 * Lifecycle of one issued copy (spec section 2.9, SR-13). Moves only forward; the three
 * terminal states have no way out.
 *
 * <pre>
 * IN_PREPARATION -> PREPARED | FAILED
 * PREPARED       -> EMISSION_ATTEMPTED | FAILED
 * EMISSION_ATTEMPTED -> EMITTED | UNDETERMINED
 * EMITTED        -> SERVER_COMPLETED | UNDETERMINED
 * </pre>
 */
public enum DistributionState {

    /** Identifier assigned; checks and marking running. No document byte sent. */
    IN_PREPARATION,

    /** Every check passed and the authenticated record is saved. No document byte sent. */
    PREPARED,

    /** The server is about to write the first document byte. */
    EMISSION_ATTEMPTED,

    /** The server started the transfer. Does not prove the client received all of it. */
    EMITTED,

    /** The server wrote the last byte. Still not proof of complete receipt. Terminal. */
    SERVER_COMPLETED,

    /** A check failed before any document byte was sent. Terminal. */
    FAILED,

    /** The transfer was interrupted or its outcome is unknown. Terminal. */
    UNDETERMINED;

    public Set<DistributionState> allowedNext() {
        return switch (this) {
            case IN_PREPARATION -> Set.of(PREPARED, FAILED);
            case PREPARED -> Set.of(EMISSION_ATTEMPTED, FAILED);
            case EMISSION_ATTEMPTED -> Set.of(EMITTED, UNDETERMINED);
            case EMITTED -> Set.of(SERVER_COMPLETED, UNDETERMINED);
            case SERVER_COMPLETED, FAILED, UNDETERMINED -> Set.of();
        };
    }

    public boolean canMoveTo(DistributionState next) {
        return allowedNext().contains(next);
    }

    public boolean isTerminal() {
        return allowedNext().isEmpty();
    }

    /** True once all checks have passed, so the final fingerprint is known. */
    public boolean requiresFinalFingerprint() {
        return switch (this) {
            case PREPARED, EMISSION_ATTEMPTED, EMITTED, SERVER_COMPLETED, UNDETERMINED -> true;
            case IN_PREPARATION, FAILED -> false;
        };
    }

    /** True if document bytes may have left the server. FAILED is never in this set. */
    public boolean mayHaveSentBytes() {
        return switch (this) {
            case EMISSION_ATTEMPTED, EMITTED, SERVER_COMPLETED, UNDETERMINED -> true;
            case IN_PREPARATION, PREPARED, FAILED -> false;
        };
    }
}
