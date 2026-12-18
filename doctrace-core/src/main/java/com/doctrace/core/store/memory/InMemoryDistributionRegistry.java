package com.doctrace.core.store.memory;

import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.error.InvalidStateTransitionException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.model.Sha256Digest;
import com.doctrace.core.store.DistributionRegistry;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Thread-safe, in-memory {@link DistributionRegistry}. Lost on restart; used until PostgreSQL is added. */
public final class InMemoryDistributionRegistry implements DistributionRegistry {

    private final ConcurrentMap<DistributionId, AuthenticatedDistribution> entries = new ConcurrentHashMap<>();

    @Override
    public void create(AuthenticatedDistribution distribution) {
        if (distribution == null) {
            throw new InvalidInputException("distribution is required");
        }
        if (distribution.record().state() != DistributionState.IN_PREPARATION) {
            throw new InvalidInputException("A new distribution must be in IN_PREPARATION");
        }
        if (entries.putIfAbsent(distribution.record().distributionId(), distribution) != null) {
            throw new ConflictException("Distribution id already used");
        }
    }

    @Override
    public void update(DistributionState expectedCurrent, AuthenticatedDistribution next) {
        if (expectedCurrent == null || next == null) {
            throw new InvalidInputException("expectedCurrent and next are required");
        }
        DistributionRecord nextRecord = next.record();
        // compute() runs atomically per key, so two concurrent updates cannot both succeed.
        entries.compute(nextRecord.distributionId(), (id, stored) -> {
            if (stored == null) {
                throw new ConflictException("Unknown distribution");
            }
            DistributionRecord current = stored.record();
            if (current.state() != expectedCurrent) {
                throw new ConflictException("Distribution state changed since it was read");
            }
            if (!current.state().canMoveTo(nextRecord.state())) {
                throw new InvalidStateTransitionException(current.state(), nextRecord.state());
            }
            if (!current.sameDistributionAs(nextRecord)) {
                throw new ConflictException("The identity of a distribution cannot change");
            }
            return next;
        });
    }

    @Override
    public Optional<AuthenticatedDistribution> find(DistributionId distributionId) {
        if (distributionId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(distributionId));
    }

    @Override
    public List<AuthenticatedDistribution> findByFinalSha256(Sha256Digest finalSha256) {
        if (finalSha256 == null) {
            return List.of();
        }
        return entries.values().stream()
                .filter(d -> finalSha256.matches(d.record().finalSha256()))
                .toList();
    }
}
