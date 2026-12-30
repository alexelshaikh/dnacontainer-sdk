package org.dnacontainer.sdk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.dnacontainer.sdk.ExecutionContext.current;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ExecutionContextTest {
    @Test
    void defaultIsSequentialAndInvalidBudgetsAndRangesAreRejected() {
        assertEquals(1, current().parallelism());
        var caller = Thread.currentThread();
        current().parallelFor(-3, 2, i -> assertSame(caller, Thread.currentThread()));
        current().parallelFor(-2, -2, i -> fail("Empty range ran an iteration."));
        assertThrows(IllegalArgumentException.class, () -> current().parallelFor(3, -1, i -> fail()));
        for (int cpus : new int[]{0, 9})
            assertThrows(IllegalArgumentException.class, () -> ExecutionContext.call(cpus, () -> fail()));
        assertEquals(1, current().parallelism());
    }

    @Test
    void coversEverySignedIndexOnceAndRunsNestedLoopsOnTheSameThread() throws Exception {
        for (int cpus : new int[]{1, 2, 8}) {
            var visits = new AtomicIntegerArray(257);
            ExecutionContext.call(cpus, () -> {
                current().parallelFor(-128, 129, i -> {
                    var outer = Thread.currentThread();
                    var inner = new int[5];
                    current().parallelFor(-2, 3, j -> {
                        assertSame(outer, Thread.currentThread());
                        assertEquals(cpus, current().parallelism());
                        inner[j + 2]++;
                    });
                    assertArrayEquals(new int[]{1, 1, 1, 1, 1}, inner);
                    visits.incrementAndGet(i + 128);
                });
                return null;
            });
            for (int i = 0; i < visits.length(); i++) assertEquals(1, visits.get(i), "Index " + (i - 128));
            assertEquals(1, current().parallelism());
        }
    }

    @Test
    void nestedCallsCanReduceButNeverIncreaseTheBudgetAndRestoreItAfterFailure() throws Exception {
        var error = new IOException("inner failure");
        String result = ExecutionContext.call(2, () -> {
            ExecutionContext.call(8, () -> {
                assertTrue(current().parallelism() >= 1 && current().parallelism() <= 2);
                return null;
            });
            assertEquals(2, current().parallelism());
            assertSame(error, assertThrows(IOException.class, () -> ExecutionContext.call(1, () -> {
                assertEquals(1, current().parallelism());
                throw error;
            })));
            assertEquals(2, current().parallelism());
            return "done";
        });
        assertEquals("done", result);
        assertEquals(1, current().parallelism());
    }

    @Test
    void propagatesWorkerFailureOnlyAfterAllActionsExitAndAllowsReuse() throws Exception {
        var caller = Thread.currentThread();
        var active = new AtomicInteger();
        var both = new CountDownLatch(2);
        var failure = new IllegalStateException("worker failure");
        ExecutionContext.call(2, () -> {
            assertSame(failure, assertThrows(IllegalStateException.class, () -> current().parallelFor(0, 2, i -> {
                active.incrementAndGet();
                try {
                    rendezvous(both);
                    if (Thread.currentThread() != caller) throw failure;
                } finally {
                    active.decrementAndGet();
                }
            })));
            assertEquals(0, active.get());
            var completed = new AtomicInteger();
            current().parallelFor(1, 24, i -> completed.incrementAndGet());
            assertEquals(23, completed.get());
            return null;
        });
        assertEquals(1, current().parallelism());
    }

    @Test
    void interruptionCancelsWorkAndPreservesTheCallersFlag() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> ExecutionContext.call(3, () -> {
                current().parallelFor(0, 100, i -> fail("Cancelled loop ran an iteration."));
                return null;
            }));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, current().parallelism());
    }

    @Test
    void largeSignedRangeDoesNotOverflowAndCapturedScopesCannotBeReused() throws Exception {
        var firstIndices = ConcurrentHashMap.<Integer>newKeySet();
        ExecutionContext captured = ExecutionContext.call(2, () -> {
            var ready = new CountDownLatch(2);
            assertThrows(IllegalStateException.class, () -> current().parallelFor(Integer.MIN_VALUE, Integer.MAX_VALUE, i -> {
                firstIndices.add(i);
                rendezvous(ready);
                throw new IllegalStateException("Stop after the first index of each partition.");
            }));
            return current();
        });
        assertEquals(2, firstIndices.size());
        assertTrue(firstIndices.contains(Integer.MIN_VALUE));
        assertThrows(IllegalStateException.class, () -> captured.parallelFor(0, 2, i -> fail()));
    }

    @Test
    void interruptingTheCallerStopsAndJoinsRunningHelpers() throws Exception {
        var started = new CountDownLatch(1);
        var exited = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        var caller = new Thread(() -> {
            try {
                assertThrows(CancellationException.class, () -> ExecutionContext.call(2, () -> {
                    current().parallelFor(0, 2, i -> {
                        if (i == 0) return;
                        started.countDown();
                        try {
                            while (true) {
                                AlgorithmPlugin.checkCancelled();
                                LockSupport.parkNanos(1_000_000);
                            }
                        } finally {
                            exited.countDown();
                        }
                    });
                    return null;
                }));
                assertTrue(Thread.currentThread().isInterrupted());
                assertEquals(0, exited.getCount());
            } catch (Throwable problem) {
                failure.set(problem);
            }
        });
        caller.setDaemon(true);
        caller.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } finally {
            caller.interrupt();
        }
        caller.join(5000);
        assertFalse(caller.isAlive());
        assertNull(failure.get());
    }

    @Test
    void concurrentScopesIncludeTheirOwnCallerAndReleaseTheirWorkers() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var ready = new CountDownLatch(2 + 8);
            var first = pool.submit(() -> participants(2, ready));
            var second = pool.submit(() -> participants(8, ready));
            assertTrue(Collections.disjoint(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
    }

    private static Set<Thread> participants(int cpus, CountDownLatch ready) throws Exception {
        var caller = Thread.currentThread();
        var threads = ConcurrentHashMap.<Thread>newKeySet();
        ExecutionContext.call(cpus, () -> {
            current().parallelFor(0, 256, i -> {
                assertEquals(cpus, current().parallelism());
                if (threads.add(Thread.currentThread())) rendezvous(ready);
            });
            return null;
        });
        assertEquals(1, current().parallelism());
        assertTrue(threads.contains(caller));
        assertEquals(cpus, threads.size());
        for (var worker : threads) {
            if (worker == caller) continue;
            worker.join(1000);
            assertFalse(worker.isAlive(), "A worker outlived its scope.");
        }
        return threads;
    }

    private static void rendezvous(CountDownLatch ready) {
        ready.countDown();
        try {
            assertTrue(ready.await(5, TimeUnit.SECONDS), "Expected all participants to run concurrently.");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
    }
}
