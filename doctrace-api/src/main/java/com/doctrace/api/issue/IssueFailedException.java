package com.doctrace.api.issue;

import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.DocTraceException;
import com.doctrace.core.id.DistributionId;
import java.util.Optional;

/**
 * Access was granted but the copy could not be produced or recorded. No document byte was
 * returned. The reason and distribution id are for logs and audit, not for the client.
 */
public final class IssueFailedException extends DocTraceException {

    private final FailureReason reason;
    private final DistributionId distributionId;

    public IssueFailedException(FailureReason reason, DistributionId distributionId, Throwable cause) {
        super("Issue failed: " + reason, cause);
        this.reason = reason;
        this.distributionId = distributionId;
    }

    public FailureReason reason() {
        return reason;
    }

    /** Empty if the failure happened before a distribution record could be saved. */
    public Optional<DistributionId> distributionId() {
        return Optional.ofNullable(distributionId);
    }
}
