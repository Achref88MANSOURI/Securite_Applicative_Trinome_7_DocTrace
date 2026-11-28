package com.doctrace.core.error;

import com.doctrace.core.distribution.DistributionState;

/** A distribution was asked to move to a state its current state does not allow. */
public final class InvalidStateTransitionException extends DocTraceException {

    private final DistributionState from;
    private final DistributionState to;

    public InvalidStateTransitionException(DistributionState from, DistributionState to) {
        super("Transition not allowed: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public DistributionState from() {
        return from;
    }

    public DistributionState to() {
        return to;
    }
}
