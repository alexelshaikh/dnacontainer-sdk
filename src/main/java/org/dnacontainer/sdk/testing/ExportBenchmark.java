package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.ExecutionContext;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.Reversible;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/** Whole-dataset timings for an author's trusted build. Validation and the fault probe run outside the timers. */
final class ExportBenchmark {
    private static final String ALPHABET = "ACGT";
    private static final LongSupplier ALLOCATED = allocationCounter();
    static final int WARMUPS = 12, RUNS = 7;
    private static final int MAX_BATCHES = 3;

    private ExportBenchmark() {}

    record Row(String dataset, int bytes, int frames, long bases, long forwardNs, long reverseNs,
               int flagged, String fault, int referenceFrames, long referenceForwardNs, long referenceReverseNs,
               Stats stats, Stats referenceStats, Reference secondary, String inputSha256, int batches) {}

    record Reference(int frames, long forwardNs, long reverseNs, Stats stats) {
        boolean noisy() {
            return stats.forwardMadNs > .15 * forwardNs || stats.reverseMadNs > .15 * reverseNs;
        }
    }

    /** Median thread allocations per whole run. Excludes setup, validation, fault probes and other threads. */
    record Stats(long forwardMinNs, long forwardMaxNs, long reverseMinNs, long reverseMaxNs, long allocatedBytes,
                 long forwardMadNs, long reverseMadNs) {}

    private static LongSupplier allocationCounter() {
        try {
            if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean threads
                    && threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled())
                return threads::getCurrentThreadAllocatedBytes;
        } catch (LinkageError | UnsupportedOperationException | SecurityException unavailable) {
            // The management extension is optional. Leave JVM-wide measurement settings unchanged.
        }
        return () -> -1;
    }

    private static long allocatedSince(long before) {
        long after = ALLOCATED.getAsLong();
        return before >= 0 && after >= before ? after - before : -1;
    }

    static List<Row> measure(AlgorithmPlugin plugin, int width) {
        return measure(plugin, width, null);
    }

    // Optional primary reference / candidate ratios, in profile order. A claim can request
    // extra samples only. It never supplies timing data, settings or functional results.
    static List<Row> measure(AlgorithmPlugin plugin, int width, double[][] claimedFactors) {
        // The baseline profile always uses one CPU, including when a caller has an enclosing CPU scope.
        try {
            return ExecutionContext.call(BenchmarkProfile.PARALLELISM, () -> serial(plugin, width, claimedFactors));
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalArgumentException("Benchmark execution failed.", failure);
        }
    }

    private static List<Row> serial(AlgorithmPlugin plugin, int width, double[][] claimedFactors) {
        if (width < 4 || width > 4096 || width % 4 != 0)
            throw new IllegalArgumentException("Choose a multiple of four from 4 to 4096 bases.");
        var settings = plugin.descriptor().resolve(Map.of());
        var rows = new ArrayList<Row>();
        var inputs = BenchmarkProfile.inputs();
        for (var input : inputs) {
            var claim = claimedFactors != null && claimedFactors.length == inputs.size() ? claimedFactors[rows.size()] : null;
            var data = new Dataset(input.label(), input.bytes(), BenchmarkProfile.sha256(input.bytes()), width, rows.size(), claim);
            rows.add(data.run(plugin, settings));
        }
        return List.copyOf(rows);
    }

    static boolean repeat(Reference measured, Reference primary, Reference secondary, double[] claim) {
        if (measured.noisy() || primary != null && primary.noisy() || secondary != null && secondary.noisy()) return true;
        if (primary == null || claim == null || claim.length != 2) return false;
        return differs(measured.forwardNs, primary.forwardNs, claim[0])
                || differs(measured.reverseNs, primary.reverseNs, claim[1]);
    }

    private static boolean differs(long measured, long reference, double claim) {
        if (measured == 0 || reference == 0 || claim <= 0 || !Double.isFinite(claim)) return false;
        double ratio = (double) reference / measured / claim;
        // Division of two rounded ratios can move an exact 20% boundary by one ULP.
        return ratio < Math.nextDown(0.8) || ratio > Math.nextUp(1.2);
    }

    record Dataset(String name, byte[] input, String inputSha256, int width, int position, double[] claim) {
        @SuppressWarnings("unchecked")
        Row run(AlgorithmPlugin plugin, Map<String, String> settings) {
            return switch (plugin.descriptor().category()) {
                case FILE_ENCODER -> {
                    var encoder = (FileEncoderPlugin<Map<String, String>, String>) plugin;
                    var candidate = file(() -> encoder.open(settings, width, () -> BenchmarkProfile.PARALLELISM));
                    // A RotatingTre codeword can need eight bases.
                    yield compare(candidate, width >= 8 ? file(() -> RotatingTreReference.open(width)) : null,
                            file(() -> TwoBitReference.open(width)));
                }
                case ERROR_CORRECTION -> {
                    var ecc = (ErrorCorrectionPlugin<Map<String, String>, String>) plugin;
                    String part = plugin.descriptor().targets().contains("payload") ? "payload" : "address";
                    yield compare(transform(ecc.capacity(part, width, settings), () -> ecc.codec(width, settings)),
                            transform(width / 3, () -> StageReference.triple(width)), null);
                }
                case OPTIMISATION -> {
                    var step = (DnaOptimisationPlugin<Map<String, String>, String>) plugin;
                    yield compare(transform(width - step.overhead(settings), () -> step.codec(settings)),
                            transform(width, StageReference::pairSwap), null);
                }
                case CONSTRAINT -> evaluate((DnaConstraintPlugin<Map<String, String>, String>) plugin, settings);
            };
        }

        Trial<byte[]> file(Supplier<FrameCodec<String>> open) {
            var encoder = open.get();
            var decoder = open.get();
            var source = input.clone();
            return new Trial<>(encoder.strandCount(input.length), () -> encoder.encodeFrames(source),
                    frames -> decoder.decodeFrames(input.length, inputSha256, frames),
                    result -> Arrays.equals(input, result) && Arrays.equals(input, source));
        }

        // Split at base boundaries and pad only the last partial frame.
        List<String> split(int capacity) {
            if (capacity < 1 || capacity > width) throw new IllegalArgumentException("Invalid input capacity.");
            var frames = new ArrayList<String>();
            var frame = new StringBuilder(capacity);
            for (byte value : input) {
                for (int shift = 6; shift >= 0; shift -= 2) {
                    frame.append(ALPHABET.charAt((value >>> shift) & 3));
                    if (frame.length() == capacity) {
                        frames.add(frame.toString());
                        frame.setLength(0);
                    }
                }
            }
            if (!frame.isEmpty()) frames.add(frame + "A".repeat(capacity - frame.length()));
            return frames;
        }

        private Row evaluate(DnaConstraintPlugin<Map<String, String>, String> rule, Map<String, String> settings) {
            var frames = split(width);
            var measured = new Samples();
            var baseline = new Samples();
            ToIntFunction<String> candidate = frame -> rule.violations(settings, frame);
            var order = new ArrayList<IntConsumer>();
            order.add(i -> measured.evaluate(candidate, frames, i));
            order.add(i -> baseline.evaluate(StageReference::gc, frames, i));
            return series(order, measured, baseline, null, null);
        }

        Trial<List<String>> transform(int capacity, Supplier<Reversible<String>> open) {
            var frames = split(capacity);
            var encoder = open.get();
            var decoder = open.get();
            return new Trial<>(frames.size(), () -> frames.stream().map(encoder::encode).toList(),
                    encoded -> encoded.stream().map(decoder::decode).toList(), frames::equals);
        }

        private Row compare(Trial<?> candidate, Trial<?> reference, Trial<?> secondary) {
            var measured = new Samples();
            var baseline = new Samples();
            var twoBit = new Samples();
            var order = new ArrayList<IntConsumer>();
            order.add(i -> measured.run(candidate, width, i));
            if (reference != null) order.add(i -> baseline.run(reference, width, i));
            if (secondary != null) order.add(i -> twoBit.run(secondary, width, i));
            return series(order, measured, reference == null ? null : baseline, secondary == null ? null : twoBit, candidate);
        }

        private Row series(List<IntConsumer> order, Samples candidate, Samples baseline, Samples twoBit, Trial<?> trial) {
            // Continue rotating through the retry so every participant gets the same measurement conditions.
            Collections.rotate(order, -position);
            rotate(order, 0, RUNS);
            var measured = candidate.result(RUNS);
            var primary = baseline == null ? null : baseline.result(RUNS);
            var secondary = twoBit == null ? null : twoBit.result(RUNS);
            String fault = trial == null ? "N/A" : trial.fault(candidate.frames);
            int batches = 1;
            if (repeat(measured, primary, secondary, claim)) {
                // Add two batches once. The combined sample count stays odd, retaining every original measurement.
                batches = MAX_BATCHES;
                int count = batches * RUNS;
                rotate(order, RUNS, count);
                measured = candidate.result(count);
                if (baseline != null) primary = baseline.result(count);
                if (twoBit != null) secondary = twoBit.result(count);
                if (trial != null && !fault.equals(trial.fault(candidate.frames)))
                    throw new IllegalArgumentException("Inconsistent benchmark fault response.");
            }
            if (primary == null) primary = new Reference(0, 0, 0, null);
            return new Row(name, input.length, measured.frames, (long) width * measured.frames,
                    measured.forwardNs, measured.reverseNs, candidate.flagged, fault, primary.frames, primary.forwardNs,
                    primary.reverseNs, measured.stats, primary.stats, secondary, inputSha256, batches);
        }

        private static void rotate(List<IntConsumer> order, int first, int end) {
            for (int i = first - WARMUPS; i < end; i++) {
                for (var run : order) run.accept(i < first ? -1 : i);
                Collections.rotate(order, -1);
            }
        }
    }

    record Trial<T>(int bound, Supplier<List<String>> encode, Function<List<String>, T> decode,
                    Predicate<T> matches) {
        void crossDecode(List<String> encoded) {
            if (!matches.test(decode.apply(encoded)))
                throw new IllegalArgumentException("Frames encoded at a different parallelism did not decode.");
        }

        String fault(List<String> frames) {
            var changed = new ArrayList<>(frames);
            String first = changed.get(0);
            changed.set(0, (first.charAt(0) == 'A' ? "C" : "A") + first.substring(1));
            try {
                return matches.test(decode.apply(List.copyOf(changed))) ? "Recovered" : "Undetected";
            } catch (IllegalArgumentException rejected) {
                return "Rejected";
            }
        }
    }

    static final class Samples {
        private final long[] forward = new long[MAX_BATCHES * RUNS], reverse = new long[MAX_BATCHES * RUNS],
                allocated = new long[MAX_BATCHES * RUNS];
        List<String> frames = List.of();
        int flagged = -1;

        void evaluate(ToIntFunction<String> rule, List<String> input, int index) {
            frames = input;
            int count = 0;
            long before = ALLOCATED.getAsLong(), start = System.nanoTime();
            for (String frame : input) if (rule.applyAsInt(frame) != 0) count++;
            long elapsed = System.nanoTime() - start;
            record(index, elapsed, 0, allocatedSince(before));
            if (flagged >= 0 && flagged != count) throw new IllegalArgumentException("Inconsistent violation count.");
            flagged = count;
        }

        <T> void run(Trial<T> trial, int width, int index) {
            long before = ALLOCATED.getAsLong(), start = System.nanoTime();
            var encoded = trial.encode.get();
            long encodeTime = System.nanoTime() - start;
            long encodeBytes = allocatedSince(before);
            if (encoded == null || encoded.isEmpty() || encoded.size() > trial.bound || encoded.size() > 65536)
                throw new IllegalArgumentException("Unexpected benchmark frame count.");
            for (String frame : encoded) {
                if (frame == null || frame.length() != width)
                    throw new IllegalArgumentException("Unexpected benchmark frame width.");
                for (int i = 0; i < width; i++) if (ALPHABET.indexOf(frame.charAt(i)) < 0)
                    throw new IllegalArgumentException("Unexpected benchmark frame character.");
            }
            if (!frames.isEmpty() && !frames.equals(encoded))
                throw new IllegalArgumentException("Inconsistent benchmark frames.");
            frames = List.copyOf(encoded);
            before = ALLOCATED.getAsLong();
            start = System.nanoTime();
            T decoded = trial.decode.apply(frames);
            long decodeTime = System.nanoTime() - start;
            long decodeBytes = allocatedSince(before);
            if (!trial.matches.test(decoded)) throw new IllegalArgumentException("Benchmark round trip failed.");
            record(index, encodeTime, Math.max(1, decodeTime),
                    encodeBytes < 0 || decodeBytes < 0 ? -1 : encodeBytes + decodeBytes);
        }

        void record(int index, long forwardNs, long reverseNs, long bytes) {
            if (index < 0) return;
            forward[index] = Math.max(1, forwardNs);
            reverse[index] = reverseNs;
            allocated[index] = bytes;
        }

        Reference result(int count) {
            var f = sorted(forward, count);
            var r = sorted(reverse, count);
            var bytes = sorted(allocated, count);
            var stats = new Stats(f[0], f[count - 1], r[0], r[count - 1],
                    bytes[0] < 0 ? -1 : bytes[count / 2], mad(f), mad(r));
            return new Reference(frames.size(), f[count / 2], r[count / 2], stats);
        }

        private static long[] sorted(long[] samples, int count) {
            var values = Arrays.copyOf(samples, count);
            Arrays.sort(values);
            return values;
        }
    }

    // Unscaled median absolute deviation in nanoseconds for an odd number of sorted samples.
    static long mad(long[] sorted) {
        long median = sorted[sorted.length / 2];
        long[] deviations = new long[sorted.length];
        for (int i = 0; i < sorted.length; i++) deviations[i] = Math.abs(sorted[i] - median);
        Arrays.sort(deviations);
        return deviations[deviations.length / 2];
    }
}
