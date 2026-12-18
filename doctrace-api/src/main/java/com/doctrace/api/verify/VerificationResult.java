package com.doctrace.api.verify;

import com.doctrace.core.model.Sha256Digest;
import java.util.List;
import java.util.UUID;

/**
 * The answer to a verification. It names distributions, never people (spec 1.3, 2.7).
 *
 * @param unmatchedMarks distinct marks that name no known distribution
 */
public record VerificationResult(
        UUID verificationId,
        Sha256Digest suspectSha256,
        Verdict verdict,
        List<DistributionMatch> matches,
        List<IntegrityAlert> alerts,
        MarkReading markReading,
        int unmatchedMarks) {

    /** Shown with every result. */
    public static final String NOTICE = "A match links this file to a technical distribution record. "
            + "It is not proof of who disclosed the file.";

    public VerificationResult {
        matches = List.copyOf(matches);
        alerts = List.copyOf(alerts);
    }

    public String notice() {
        return NOTICE;
    }
}
