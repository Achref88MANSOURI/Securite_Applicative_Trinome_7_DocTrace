package com.doctrace.api.verify;

import com.doctrace.core.id.DistributionId;

/** A record or mark that was excluded from attribution, and why. Each one is audited. */
public record IntegrityAlert(DistributionId distributionId, AlertKind kind) {
}
