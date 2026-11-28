package com.doctrace.api.capacity;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Per-user quotas (spec 5.6): at most 30 operations per hour and 200 per day, counted
 * separately for each operation over sliding windows. Every attempt counts, refused ones
 * included, so the quota also slows down guessing of document ids.
 */
public final class UserQuota {

    public static final int PER_HOUR = 30;
    public static final int PER_DAY = 200;

    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    private record Key(UserId user, Operation operation) {
    }

    private final Clock clock;
    private final int perHour;
    private final int perDay;
    private final ConcurrentMap<Key, Deque<Instant>> windows = new ConcurrentHashMap<>();

    public UserQuota(Clock clock) {
        this(clock, PER_HOUR, PER_DAY);
    }

    UserQuota(Clock clock, int perHour, int perDay) {
        if (clock == null || perHour < 1 || perDay < perHour) {
            throw new InvalidInputException("invalid quota settings");
        }
        this.clock = clock;
        this.perHour = perHour;
        this.perDay = perDay;
    }

    /** Counts one attempt, or refuses it with a CapacityException of kind QUOTA. */
    public void acquire(UserId user, Operation operation) {
        if (user == null || operation == null) {
            throw new InvalidInputException("user and operation are required");
        }
        Deque<Instant> window = windows.computeIfAbsent(new Key(user, operation), k -> new ArrayDeque<>());
        synchronized (window) {
            Instant now = clock.instant();
            while (!window.isEmpty() && !window.peekFirst().isAfter(now.minus(DAY))) {
                window.pollFirst();
            }
            if (window.size() >= perDay) {
                throw refusal(window.peekFirst().plus(DAY), now);
            }
            Instant hourAgo = now.minus(HOUR);
            int lastHour = 0;
            Instant oldestInHour = null;
            for (Instant t : window) {
                if (t.isAfter(hourAgo)) {
                    lastHour++;
                    if (oldestInHour == null) {
                        oldestInHour = t;
                    }
                }
            }
            if (lastHour >= perHour) {
                throw refusal(oldestInHour.plus(HOUR), now);
            }
            window.addLast(now);
        }
    }

    private static CapacityException refusal(Instant freeAt, Instant now) {
        return new CapacityException(CapacityException.Kind.QUOTA, Duration.between(now, freeAt).toSeconds() + 1);
    }
}
