package com.doctrace.api.capacity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** SR-19: bounded concurrency and queue, refusal without starting work, bounded waiting. */
class JobGateTest {

    @Test
    void returnsTheResultAndPassesExceptionsThroughUnchanged() {
        try (JobGate gate = JobGate.standard(Executors.defaultThreadFactory())) {
            assertEquals("ok", gate.run(() -> "ok", r -> { }));
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> gate.run(() -> { throw new IllegalStateException("boom"); }, r -> { }));
            assertEquals("boom", e.getMessage());
        }
    }

    @Test
    void theStandardGateAcceptsFourRunningAndTwentyWaitingAndRefusesTheNext() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger started = new AtomicInteger();
        try (JobGate gate = JobGate.standard(Executors.defaultThreadFactory())) {
            List<Thread> callers = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                Thread t = Thread.ofVirtual().start(() -> gate.run(() -> {
                    started.incrementAndGet();
                    release.await();
                    return 1;
                }, r -> { }));
                callers.add(t);
            }
            waitUntil(() -> gate.load() == 24);
            assertEquals(4, started.get(), "only 4 jobs run at once");

            AtomicInteger ranExtra = new AtomicInteger();
            CapacityException e = assertThrows(CapacityException.class, () -> gate.run(() -> {
                ranExtra.incrementAndGet();
                return 1;
            }, r -> { }));
            assertEquals(CapacityException.Kind.BUSY, e.kind());
            assertEquals(0, ranExtra.get(), "a refused job is never started");

            release.countDown();
            for (Thread t : callers) {
                t.join(10_000);
            }
            assertEquals(24, started.get());
        }
    }

    @Test
    void aSlowJobTimesOutAndItsLateResultIsCleanedUp() throws Exception {
        AtomicReference<String> cleaned = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        try (JobGate gate = new JobGate(Executors.defaultThreadFactory(), 1, 1, Duration.ofMillis(200))) {
            CapacityException e = assertThrows(CapacityException.class, () -> gate.run(() -> {
                sleepIgnoringInterrupts(600);
                done.countDown();
                return "late copy";
            }, cleaned::set));

            assertEquals(CapacityException.Kind.TIMEOUT, e.kind());
            assertTrue(done.await(5, TimeUnit.SECONDS));
            waitUntil(() -> cleaned.get() != null);
            assertEquals("late copy", cleaned.get());
        }
    }

    @Test
    void aJobThatIgnoresInterruptionKeepsItsSlotUntilItReallyEnds() throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        try (JobGate gate = new JobGate(Executors.defaultThreadFactory(), 1, 0, Duration.ofMillis(100))) {
            assertThrows(CapacityException.class, () -> gate.run(() -> {
                sleepIgnoringInterrupts(500);
                finished.countDown();
                return 1;
            }, r -> { }));

            CapacityException busy = assertThrows(CapacityException.class, () -> gate.run(() -> 2, r -> { }));
            assertEquals(CapacityException.Kind.BUSY, busy.kind(), "never more running jobs than workers");

            assertTrue(finished.await(5, TimeUnit.SECONDS));
            waitUntil(() -> gate.load() == 0);
            assertEquals(3, gate.run(() -> 3, r -> { }));
        }
    }

    @Test
    void aResultTakenInTimeIsNotCleanedUp() {
        AtomicReference<Object> cleaned = new AtomicReference<>();
        try (JobGate gate = JobGate.standard(Executors.defaultThreadFactory())) {
            assertEquals("mine", gate.run(() -> "mine", cleaned::set));
        }
        assertEquals(null, cleaned.get());
    }

    private static void sleepIgnoringInterrupts(long millis) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (System.nanoTime() < end) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException ignored) {
                // like PDFBox: keeps going
            }
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError("condition not reached");
            }
            Thread.sleep(5);
        }
    }
}
