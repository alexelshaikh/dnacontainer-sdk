package org.dnacontainer.sdk;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/**
 * The host's CPU allowance for one algorithm invocation. All four plugin categories can use
 * {@link #current()} from their methods. Obtain the context at execution time because the host
 * may choose a different allowance for a later invocation. Outside a scope loops run sequentially.
 *
 * <p>Write independent results to their own indices. A completed loop makes every result visible
 * to its caller, even when iterations finish out of order.
 * <pre>{@code
 * String[] output = new String[count];
 * ExecutionContext.current().parallelFor(0, count, i -> output[i] = encodeFrame(i));
 * }</pre>
 *
 * @since 0.5.0
 */
public final class ExecutionContext {
    private static final ThreadLocal<ExecutionContext> CURRENT = new ThreadLocal<>();
    private static final ExecutionContext SEQUENTIAL = new ExecutionContext(1, null);
    private final int parallelism;
    private final Scope scope;

    private ExecutionContext(int parallelism, Scope scope) {
        this.parallelism = parallelism;
        this.scope = scope;
    }

    /** {@return the allowance active on this thread, or a sequential context outside a call} */
    public static ExecutionContext current() {
        var context = CURRENT.get();
        return context == null ? SEQUENTIAL : context;
    }

    /** {@return the maximum number of participants, including the calling thread} */
    public int parallelism() {
        return parallelism;
    }

    /**
     * Run a host invocation or local test with an explicit CPU allowance. Nested calls can reduce
     * the allowance. They reuse the outer scope and cannot increase its limit. The outermost call
     * releases its workers before returning, including when a check fails or the caller is interrupted.
     *
     * @param cpus requested allowance, from 1 to 8
     * @param work the operation to run on the calling thread
     * @param <T> result type
     * @return the operation's result
     * @throws Exception if the operation fails
     * @throws IllegalArgumentException if the allowance is outside the supported range
     */
    public static <T> T call(int cpus, Callable<T> work) throws Exception {
        if (cpus < 1 || cpus > 8) throw new IllegalArgumentException("Use an allowance of 1 to 8 CPUs.");
        Objects.requireNonNull(work);
        AlgorithmPlugin.checkCancelled();
        var previous = CURRENT.get();
        if (previous != null) cpus = Math.min(cpus, previous.parallelism);
        var scope = previous != null ? previous.scope : cpus == 1 ? null : new Scope(cpus);
        CURRENT.set(new ExecutionContext(cpus, scope));
        try {
            T value = work.call();
            AlgorithmPlugin.checkCancelled();
            return value;
        } finally {
            if (previous != null) CURRENT.set(previous);
            else {
                CURRENT.remove();
                if (scope != null) scope.close();
            }
        }
    }

    /**
     * Run each independent iteration once. Nested loops execute inline on the invoking thread.
     * A failure stops new iterations, interrupts outstanding helpers and propagates after all
     * participants have exited. Continue polling {@link AlgorithmPlugin#checkCancelled()} in long
     * operations. Do not wait for another iteration to run.
     *
     * @param fromInclusive first index, included
     * @param toExclusive end index, excluded
     * @param action independent work for one index
     * @throws IllegalArgumentException for a reversed range
     * @throws IllegalStateException if the context has escaped its invocation
     * @throws CancellationException if interrupted
     */
    public void parallelFor(int fromInclusive, int toExclusive, IntConsumer action) {
        if (current() != this) throw new IllegalStateException("Use ExecutionContext.current() inside the invocation.");
        if (toExclusive < fromInclusive) throw new IllegalArgumentException("The end must be at least the start.");
        Objects.requireNonNull(action);
        AlgorithmPlugin.checkCancelled();
        if (fromInclusive == toExclusive) return;
        var active = scope == null ? null : scope.active;
        if (parallelism == 1 || active != null) {
            runRange(fromInclusive, toExclusive, action, active);
            return;
        }

        long length = (long) toExclusive - fromInclusive;
        int parts = (int) Math.min(parallelism, length);
        var loop = new Loop(parts - 1);
        scope.active = loop;
        int dispatched = 0;
        try {
            for (int i = 1; i < parts && loop.failure == null; i++) {
                int slot = i - 1;
                int start = (int) (fromInclusive + length * i / parts);
                int end = (int) (fromInclusive + length * (i + 1) / parts);
                scope.pool.execute(() -> {
                    CURRENT.set(this);
                    try {
                        if (loop.enter(slot)) runRange(start, end, action, loop);
                    } catch (Throwable failure) {
                        loop.fail(failure);
                    } finally {
                        CURRENT.remove();
                        loop.leave(slot);
                    }
                });
                dispatched++;
            }
            runRange(fromInclusive, (int) (fromInclusive + length / parts), action, loop);
        } catch (Throwable failure) {
            loop.fail(failure);
        } finally {
            for (int i = dispatched; i < parts - 1; i++) loop.done.countDown();
            loop.join();
            scope.active = null;
        }
        if (loop.failure instanceof RuntimeException error) throw error;
        if (loop.failure instanceof Error error) throw error;
        if (loop.failure != null) throw new IllegalStateException("Parallel iteration failed.", loop.failure);
    }

    private static void runRange(int start, int end, IntConsumer action, Loop loop) {
        for (int index = start; index < end; index++) {
            if (loop != null && loop.failure != null) return;
            AlgorithmPlugin.checkCancelled();
            action.accept(index);
        }
        AlgorithmPlugin.checkCancelled();
    }

    // At most one outer loop is active per invocation. Helpers are started on demand and
    // reused across its loops, with no inherited application thread locals or shared pool.
    private static final class Scope {
        final ExecutorService pool;
        volatile Loop active;

        Scope(int cpus) {
            pool = Executors.newFixedThreadPool(cpus - 1, task -> {
                var thread = new Thread(null, task, "dna-sdk-helper", 0, false);
                thread.setDaemon(true);
                return thread;
            });
        }

        void close() {
            pool.shutdown();
            boolean interrupted = false;
            while (!pool.isTerminated()) {
                try {
                    pool.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
                } catch (InterruptedException stopped) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    // Count actual task exits. Cancelling a Future alone can signal completion while its
    // action still has access to a plugin's output buffer.
    private static final class Loop {
        final CountDownLatch done;
        final Thread[] helpers;
        volatile Throwable failure;

        Loop(int count) {
            done = new CountDownLatch(count);
            helpers = new Thread[count];
        }

        synchronized boolean enter(int slot) {
            if (failure != null) return false;
            helpers[slot] = Thread.currentThread();
            return true;
        }

        synchronized void leave(int slot) {
            helpers[slot] = null;
            done.countDown();
        }

        synchronized void fail(Throwable problem) {
            if (failure != null) return;
            failure = problem;
            for (Thread helper : helpers)
                if (helper != null && helper != Thread.currentThread()) helper.interrupt();
        }

        void join() {
            boolean interrupted = false;
            for (;;) {
                try {
                    done.await();
                    break;
                } catch (InterruptedException stopped) {
                    interrupted = true;
                    fail(new CancellationException("Algorithm execution cancelled."));
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
