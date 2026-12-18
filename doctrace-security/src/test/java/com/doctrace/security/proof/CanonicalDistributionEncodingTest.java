package com.doctrace.security.proof;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.Sha256Digest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class CanonicalDistributionEncodingTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");

    private static DistributionRecord start(String recipient, Instant at) {
        return DistributionRecord.start(
                DistributionId.parse("11111111-1111-4111-8111-111111111111"),
                DocumentId.parse("22222222-2222-4222-8222-222222222222"),
                VersionId.parse("33333333-3333-4333-8333-333333333333"),
                new UserId(recipient), at);
    }

    @Test
    void isDeterministicAndStartsWithItsLabel() {
        byte[] a = CanonicalDistributionEncoding.encode(start("reader-a", T0));
        byte[] b = CanonicalDistributionEncoding.encode(start("reader-a", T0));

        assertArrayEquals(a, b);
        String head = new String(Arrays.copyOfRange(a, 4, 4 + 16), StandardCharsets.US_ASCII);
        assertTrue(head.equals("DOCTRACE-DIST-v1"));
    }

    @Test
    void distinguishesAbsentFromPresentValues() {
        DistributionRecord inPreparation = start("reader-a", T0);
        DistributionRecord failedWithoutFingerprint = inPreparation.failed(FailureReason.MARKING_FAILED, T0);
        DistributionRecord failedAfterPrepared = inPreparation.prepared(new Sha256Digest(new byte[32]), T0)
                .failed(FailureReason.MARKING_FAILED, T0);

        assertFalse(Arrays.equals(
                CanonicalDistributionEncoding.encode(failedWithoutFingerprint),
                CanonicalDistributionEncoding.encode(failedAfterPrepared)));
    }

    @Test
    void millisecondsAreAuthenticated() {
        assertFalse(Arrays.equals(
                CanonicalDistributionEncoding.encode(start("reader-a", T0)),
                CanonicalDistributionEncoding.encode(start("reader-a", T0.plusMillis(1)))));
    }

    @Test
    void subMillisecondDifferencesAreRoundedAwaySoADatabaseRoundTripKeepsTheEncoding() {
        // A database keeping microseconds returns .123456 for a value written as .123456789;
        // both are rounded to .123 when the record is created, so the encoding is unchanged.
        assertArrayEquals(
                CanonicalDistributionEncoding.encode(start("reader-a", T0.plusNanos(123_456_789))),
                CanonicalDistributionEncoding.encode(start("reader-a", T0.plusNanos(123_456_000))));
    }

    @Test
    void recipientBoundariesCannotBeShifted() {
        // Without length prefixes "reader-a" followed by the state could collide with "reader-aI"...
        assertFalse(Arrays.equals(
                CanonicalDistributionEncoding.encode(start("reader-a", T0)),
                CanonicalDistributionEncoding.encode(start("reader-aI", T0))));
    }
}
