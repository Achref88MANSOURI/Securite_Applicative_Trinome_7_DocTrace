package com.doctrace.api.capacity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.id.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Spec 5.6: 30 per hour, 200 per day, per user and operation. */
class UserQuotaTest {

    private static final UserId A = new UserId("reader-a");
    private static final UserId B = new UserId("reader-b");

    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-11-28T08:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @Test
    void thirtyPerHourThenRefusedUntilTheOldestLeavesTheWindow() {
        MovableClock clock = new MovableClock();
        UserQuota quota = new UserQuota(clock);
        for (int i = 0; i < 30; i++) {
            quota.acquire(A, Operation.DOWNLOAD);
            clock.advance(Duration.ofSeconds(10));
        }

        CapacityException e = assertThrows(CapacityException.class, () -> quota.acquire(A, Operation.DOWNLOAD));
        assertEquals(CapacityException.Kind.QUOTA, e.kind());
        assertEquals(3301, e.retryAfterSeconds(), "the first attempt leaves the window 3300 s from now");

        clock.advance(Duration.ofSeconds(3301));
        quota.acquire(A, Operation.DOWNLOAD);
    }

    @Test
    void twoHundredPerDay() {
        MovableClock clock = new MovableClock();
        UserQuota quota = new UserQuota(clock);
        for (int i = 0; i < 200; i++) {
            quota.acquire(A, Operation.DOWNLOAD);
            clock.advance(Duration.ofMinutes(3)); // 20 per hour, under the hourly limit
        }

        CapacityException e = assertThrows(CapacityException.class, () -> quota.acquire(A, Operation.DOWNLOAD));
        assertTrue(e.retryAfterSeconds() > 0 && e.retryAfterSeconds() <= 86_400);
    }

    @Test
    void usersAndOperationsAreCountedSeparately() {
        UserQuota quota = new UserQuota(new MovableClock());
        for (int i = 0; i < 30; i++) {
            quota.acquire(A, Operation.DOWNLOAD);
        }

        quota.acquire(B, Operation.DOWNLOAD);
        quota.acquire(A, Operation.VERIFY);
        quota.acquire(A, Operation.PUBLISH);
        assertThrows(CapacityException.class, () -> quota.acquire(A, Operation.DOWNLOAD));
    }
}
