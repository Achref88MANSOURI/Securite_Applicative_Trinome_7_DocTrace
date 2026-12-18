package com.doctrace.api.issue;

import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.store.DistributionRegistry;
import com.doctrace.security.proof.DistributionProofs;
import java.time.Instant;
import java.util.Optional;

/**
 * Saves each state of a distribution with a fresh HMAC tag (SR-14). Updates are
 * compare-and-set on the previous state, so two runs cannot both move the same record.
 */
final class DistributionTracker {

    private final DistributionRegistry registry;
    private final DistributionProofs proofs;

    DistributionTracker(DistributionRegistry registry, DistributionProofs proofs) {
        this.registry = registry;
        this.proofs = proofs;
    }

    DistributionRecord create(DistributionRecord record) {
        registry.create(proofs.sign(record));
        return record;
    }

    /** Saves {@code next} in place of {@code current}; fails if the stored state is no longer current's. */
    DistributionRecord advance(DistributionRecord current, DistributionRecord next) {
        registry.update(current.state(), proofs.sign(next));
        return next;
    }

    /** Best effort: on a path that is already failing, a second error must not hide the first. */
    Optional<DistributionRecord> tryFail(DistributionRecord current, FailureReason reason, Instant at,
            Throwable failure) {
        try {
            return Optional.of(advance(current, current.failed(reason, at)));
        } catch (RuntimeException e) {
            attach(failure, e);
            return Optional.empty();
        }
    }

    /** Best effort, as {@link #tryFail}. */
    Optional<DistributionRecord> tryUndetermined(DistributionRecord current, Instant at, Throwable failure) {
        try {
            return Optional.of(advance(current, current.undetermined(at)));
        } catch (RuntimeException e) {
            attach(failure, e);
            return Optional.empty();
        }
    }

    private static void attach(Throwable failure, RuntimeException secondary) {
        if (failure != null) {
            failure.addSuppressed(secondary);
        }
    }
}
