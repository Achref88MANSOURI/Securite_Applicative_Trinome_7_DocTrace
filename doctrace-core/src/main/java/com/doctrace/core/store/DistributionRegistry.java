package com.doctrace.core.store;

import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.model.Sha256Digest;
import java.util.List;
import java.util.Optional;

/**
 * Registry of distributions. Records are never deleted; an update is a compare-and-set
 * that must follow an allowed state transition.
 */
public interface DistributionRegistry {

    /**
     * Saves a new distribution. It must be in IN_PREPARATION, otherwise an
     * InvalidInputException is thrown; a ConflictException if the id is already used.
     */
    void create(AuthenticatedDistribution distribution);

    /**
     * Replaces the stored record with {@code next} only if the stored state is still
     * {@code expectedCurrent} (otherwise ConflictException), the move to the next state
     * is allowed (otherwise InvalidStateTransitionException), and the identity of the copy
     * is unchanged (otherwise ConflictException).
     */
    void update(DistributionState expectedCurrent, AuthenticatedDistribution next);

    Optional<AuthenticatedDistribution> find(DistributionId distributionId);

    /** Distributions whose final copy has exactly this SHA-256. */
    List<AuthenticatedDistribution> findByFinalSha256(Sha256Digest finalSha256);
}
