package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.Reversible;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Framework-independent checks for trusted code running in the caller's JVM.
 * Failed assertions raise {@link AssertionError}. Unless a check expects a rejection,
 * exceptions from the plugin can also reach the caller.
 */
public final class ContractChecks {
    private ContractChecks() {}

    /**
     * Generate synthetic inputs around a byte boundary.
     *
     * @param boundary byte length from 1 through 1,000,000
     * @return six arrays covering empty input, one byte, the sizes immediately below,
     *         at and above the boundary, and all 256 byte values in unsigned order
     * @throws IllegalArgumentException if the boundary is out of range
     */
    public static List<byte[]> vectors(int boundary) {
        if (boundary < 1 || boundary > 1_000_000) throw new IllegalArgumentException("Invalid fixture boundary.");
        var values = new byte[256];
        for (int i = 0; i < values.length; i++) values[i] = (byte) i;
        return List.of(new byte[0], new byte[]{-1}, new byte[boundary - 1], new byte[boundary],
                new byte[boundary + 1], values);
    }

    /**
     * Check that the encoder preserves the input and respects its frame bound and width.
     * Verify exact recovery and rejection of an incorrect SHA-256 using the same codec.
     *
     * @param codec file codec under test
     * @param width expected bases per frame
     * @param input original bytes for this case
     * @throws AssertionError if the input changes, sizing or recovery fails, or the wrong digest is accepted
     */
    public static void roundTrip(FrameCodec<String> codec, int width, byte[] input) {
        var original = input.clone();
        int bound = codec.strandCount(input.length);
        var frames = List.copyOf(codec.encodeFrames(input));
        require(Arrays.equals(original, input), "Encoder changed the source bytes.");
        require(frames.size() <= bound, "The strand count exceeds the size estimate.");
        for (String frame : frames) require(frame.length() == width, "Unexpected frame width.");
        String expected;
        try {
            expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        byte[] decoded = codec.decodeFrames(original.length, expected, frames);
        require(Arrays.equals(original, decoded), "Decoder returned different bytes.");
        String wrong = (expected.startsWith("0") ? "1" : "0") + expected.substring(1);
        rejects(() -> codec.decodeFrames(original.length, wrong, frames));
    }

    /**
     * Inspect every byte length from zero through the limit. Check endpoint ordering,
     * coverage and a nondecreasing frame bound within each interval.
     *
     * @param <C> settings type
     * @param plugin file encoder under test
     * @param config resolved plugin settings
     * @param width available bases per frame
     * @param limit largest byte length to check, from 0 through 1,000,000
     * @throws IllegalArgumentException if the test range is unsupported
     * @throws AssertionError if the checkpoints or frame counts violate the sizing contract
     */
    public static <C> void sizing(FileEncoderPlugin<C, String> plugin, C config, int width, int limit) {
        if (limit < 0 || limit > 1_000_000) throw new IllegalArgumentException("Invalid test range.");
        var codec = plugin.open(config, width, () -> 1);
        int start = 0;
        for (int end : plugin.sizingCheckpoints(config, limit)) {
            require(end >= start && end <= limit, "Unordered or out-of-range checkpoint.");
            int last = 0;
            for (int length = start; length <= end; length++) {
                int count = codec.strandCount(length);
                require(count >= last, "Missing checkpoint before size " + length + ".");
                last = count;
            }
            start = end + 1;
        }
        require(start == limit + 1, "The last checkpoint must cover the limit.");
    }

    /**
     * Check the output width and lossless recovery of one sequence.
     *
     * @param codec transform under test
     * @param value unencoded input
     * @param expectedWidth expected bases after encoding
     * @throws AssertionError if the width or recovered value differs
     */
    public static void reversible(Reversible<String> codec, String value, int expectedWidth) {
        String encoded = codec.encode(value);
        require(encoded.length() == expectedWidth, "Incorrect sizing for a reversible step.");
        require(value.equals(codec.decode(encoded)), "Reversible step lost data.");
    }

    /**
     * Compare the complete constraint result with the expected flags.
     *
     * @param <C> settings type
     * @param plugin constraint evaluator under test
     * @param config resolved plugin settings
     * @param input sequence to evaluate
     * @param expectedMask expected bit mask, or zero for no violations
     * @throws AssertionError if the mask differs
     */
    public static <C> void flags(DnaConstraintPlugin<C, String> plugin, C config, String input, int expectedMask) {
        require(plugin.violations(config, input) == expectedMask, "Unexpected constraint result.");
    }

    /**
     * Expect an {@link IllegalArgumentException} when handling invalid input.
     * Other exceptions propagate to the caller.
     *
     * @param operation call that should reject its input
     * @throws AssertionError if the operation returns normally
     */
    public static void rejects(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid input accepted.");
    }

    /**
     * Run a check twice concurrently, then once with the thread already interrupted.
     * The last call must throw {@link CancellationException} and preserve the interrupt.
     * Each phase has a ten-second timeout. Test cancellation during long calls separately.
     *
     * @param check repeatable operation on valid input with its own result assertions
     * @throws AssertionError if a phase fails, times out or is interrupted by the caller
     */
    public static void concurrencyAndCancellation(Runnable check) {
        var pool = Executors.newFixedThreadPool(2, task -> {
            var thread = new Thread(task, "sdk-contract-check");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var ready = new CountDownLatch(2);
            var pair = pool.invokeAll(java.util.Collections.nCopies(2, () -> {
                ready.countDown();
                ready.await();
                check.run();
                return null;
            }), 10, TimeUnit.SECONDS);
            for (var call : pair) call.get();
            pool.submit(() -> {
                Thread.currentThread().interrupt();
                try {
                    check.run();
                    throw new AssertionError("Interrupted call returned normally.");
                } catch (CancellationException expected) {
                    require(Thread.currentThread().isInterrupted(), "Cancellation lost the interrupt signal.");
                } finally {
                    Thread.interrupted();
                }
            }).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Contract checks interrupted.", interrupted);
        } catch (ExecutionException | TimeoutException | CancellationException failed) {
            throw new AssertionError("Concurrent call failed or timed out.", failed);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }
}
