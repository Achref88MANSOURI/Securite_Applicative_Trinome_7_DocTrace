package com.doctrace.api.capacity;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Bounded execution of costly jobs (spec 5.6): 4 running, 20 waiting, 30 seconds.
 * <ul>
 *   <li>A job that finds no running slot and no queue place is refused at once (BUSY):
 *       nothing is started for it.</li>
 *   <li>The caller waits at most 30 seconds, queue time included (TIMEOUT). The job is then
 *       cancelled; a job that cannot be interrupted keeps its slot until it really ends, so
 *       there are never more than 4 jobs running.</li>
 *   <li>A result that arrives after the caller gave up is handed to the clean-up callback,
 *       so for example a prepared copy is abandoned instead of left waiting.</li>
 * </ul>
 * The 30-second limit bounds the wait, not the work: PDFBox cannot be interrupted. Stopping
 * the work itself is the job of the isolated worker (spec 5.5), a later step.
 */
public final class JobGate implements AutoCloseable {

    private static final long RETRY_AFTER_SECONDS = 5;

    private enum Outcome { PENDING, TAKEN, ABANDONED }

    private final ThreadPoolExecutor executor;
    private final Duration timeout;

    public JobGate(ThreadFactory threads, int workers, int queueCapacity, Duration timeout) {
        if (threads == null || workers < 1 || queueCapacity < 0 || timeout == null || timeout.isNegative()) {
            throw new InvalidInputException("invalid gate settings");
        }
        this.executor = new ThreadPoolExecutor(workers, workers, 0, TimeUnit.MILLISECONDS,
                queueCapacity == 0 ? new java.util.concurrent.SynchronousQueue<>() : new ArrayBlockingQueue<>(queueCapacity),
                threads, new ThreadPoolExecutor.AbortPolicy());
        this.timeout = timeout;
    }

    public static JobGate standard(ThreadFactory threads) {
        return new JobGate(threads, DocTraceLimits.MAX_ACTIVE_JOBS, DocTraceLimits.JOB_QUEUE_CAPACITY,
                DocTraceLimits.JOB_TIMEOUT);
    }

    /**
     * Runs {@code job} and returns its result, or throws its exception unchanged.
     *
     * @param lateResult receives the result if it arrives after the caller gave up
     * @throws CapacityException BUSY if there is no room, TIMEOUT if the job took too long
     */
    public <T> T run(Callable<T> job, Consumer<? super T> lateResult) {
        if (job == null || lateResult == null) {
            throw new InvalidInputException("job and lateResult are required");
        }
        AtomicReference<Outcome> outcome = new AtomicReference<>(Outcome.PENDING);
        Callable<T> guarded = () -> {
            T result = job.call();
            if (!outcome.compareAndSet(Outcome.PENDING, Outcome.TAKEN) && result != null) {
                lateResult.accept(result);
            }
            return result;
        };

        Future<T> future;
        try {
            future = executor.submit(guarded);
        } catch (RejectedExecutionException e) {
            throw new CapacityException(CapacityException.Kind.BUSY, RETRY_AFTER_SECONDS);
        }
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (outcome.compareAndSet(Outcome.PENDING, Outcome.ABANDONED)) {
                future.cancel(true);
                executor.purge();
                throw new CapacityException(CapacityException.Kind.TIMEOUT, RETRY_AFTER_SECONDS);
            }
            // The job finished at the very moment the wait ended: its result is ours.
            return getFinished(future);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (outcome.compareAndSet(Outcome.PENDING, Outcome.ABANDONED)) {
                future.cancel(true);
                executor.purge();
            }
            throw new CapacityException(CapacityException.Kind.TIMEOUT, RETRY_AFTER_SECONDS);
        } catch (ExecutionException e) {
            throw rethrow(e.getCause());
        }
    }

    private static <T> T getFinished(Future<T> future) {
        try {
            return future.get();
        } catch (ExecutionException e) {
            throw rethrow(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CapacityException(CapacityException.Kind.TIMEOUT, RETRY_AFTER_SECONDS);
        }
    }

    private static RuntimeException rethrow(Throwable cause) {
        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Job failed", cause);
    }

    /** Running plus waiting jobs, for monitoring (spec 5.6 alerts at 80 % of the queue). */
    public int load() {
        return executor.getActiveCount() + executor.getQueue().size();
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
