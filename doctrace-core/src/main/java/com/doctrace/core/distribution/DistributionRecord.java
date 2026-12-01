package com.doctrace.core.distribution;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.error.InvalidStateTransitionException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.Sha256Digest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * The facts about one issued copy (SR-13). Immutable: each state change returns a new
 * record, and the security module authenticates every new record (SR-14).
 *
 * <p>Both timestamps are rounded down to the millisecond on creation, so a record read
 * back from a database that keeps milliseconds or better still matches its tag.
 *
 * @param issuedAt       when the distribution identifier was assigned (UTC)
 * @param stateChangedAt when the current state was entered (UTC)
 * @param finalSha256    SHA-256 of the marked copy; required once checks have passed
 * @param failureReason  set if and only if the state is FAILED
 */
public record DistributionRecord(
        DistributionId distributionId,
        DocumentId documentId,
        VersionId versionId,
        UserId recipient,
        Instant issuedAt,
        DistributionState state,
        Instant stateChangedAt,
        Sha256Digest finalSha256,
        FailureReason failureReason) {

    public DistributionRecord {
        require(distributionId, "distributionId");
        require(documentId, "documentId");
        require(versionId, "versionId");
        require(recipient, "recipient");
        require(issuedAt, "issuedAt");
        require(state, "state");
        require(stateChangedAt, "stateChangedAt");
        issuedAt = issuedAt.truncatedTo(ChronoUnit.MILLIS);
        stateChangedAt = stateChangedAt.truncatedTo(ChronoUnit.MILLIS);
        if (stateChangedAt.isBefore(issuedAt)) {
            throw new InvalidInputException("stateChangedAt must not be before issuedAt");
        }
        if (state.requiresFinalFingerprint() && finalSha256 == null) {
            throw new InvalidInputException("finalSha256 is required in state " + state);
        }
        if (state == DistributionState.IN_PREPARATION && finalSha256 != null) {
            throw new InvalidInputException("finalSha256 must not be set in state " + state);
        }
        if ((state == DistributionState.FAILED) != (failureReason != null)) {
            throw new InvalidInputException("failureReason must be set exactly when the state is FAILED");
        }
    }

    /** A new distribution in {@link DistributionState#IN_PREPARATION}. */
    public static DistributionRecord start(
            DistributionId distributionId,
            DocumentId documentId,
            VersionId versionId,
            UserId recipient,
            Instant issuedAt) {
        return new DistributionRecord(distributionId, documentId, versionId, recipient,
                issuedAt, DistributionState.IN_PREPARATION, issuedAt, null, null);
    }

    /** All checks passed; records the fingerprint of the final copy. */
    public DistributionRecord prepared(Sha256Digest finalFingerprint, Instant at) {
        require(finalFingerprint, "finalSha256");
        return moveTo(DistributionState.PREPARED, at, finalFingerprint, null);
    }

    /** A check failed before any document byte was sent. */
    public DistributionRecord failed(FailureReason reason, Instant at) {
        require(reason, "failureReason");
        return moveTo(DistributionState.FAILED, at, finalSha256, reason);
    }

    public DistributionRecord emissionAttempted(Instant at) {
        return moveTo(DistributionState.EMISSION_ATTEMPTED, at, finalSha256, null);
    }

    public DistributionRecord emitted(Instant at) {
        return moveTo(DistributionState.EMITTED, at, finalSha256, null);
    }

    public DistributionRecord serverCompleted(Instant at) {
        return moveTo(DistributionState.SERVER_COMPLETED, at, finalSha256, null);
    }

    public DistributionRecord undetermined(Instant at) {
        return moveTo(DistributionState.UNDETERMINED, at, finalSha256, null);
    }

    /** True if both records describe the same copy, i.e. only state-related fields differ. */
    public boolean sameDistributionAs(DistributionRecord other) {
        return other != null
                && distributionId.equals(other.distributionId)
                && documentId.equals(other.documentId)
                && versionId.equals(other.versionId)
                && recipient.equals(other.recipient)
                && issuedAt.equals(other.issuedAt);
    }

    private DistributionRecord moveTo(
            DistributionState next, Instant at, Sha256Digest fingerprint, FailureReason reason) {
        require(at, "stateChangedAt");
        if (!state.canMoveTo(next)) {
            throw new InvalidStateTransitionException(state, next);
        }
        if (at.truncatedTo(ChronoUnit.MILLIS).isBefore(stateChangedAt)) {
            throw new InvalidInputException("stateChangedAt must not go backwards");
        }
        return new DistributionRecord(distributionId, documentId, versionId, recipient,
                issuedAt, next, at, fingerprint, reason);
    }

    private static void require(Object value, String field) {
        if (value == null) {
            throw new InvalidInputException(field + " is required");
        }
    }
}
