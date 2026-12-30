package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.ExecutionContext;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.OrderedFrameCodec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Fixed input and settings across CPU budgets. Only the plugin schedules parallel work. */
final class ExportScaling {
    private static final int RANDOM = 2;
    static final BenchmarkProfile.Sample SAMPLE = BenchmarkProfile.samples().get(RANDOM);

    private ExportScaling() {}

    record Level(int parallelism, long forwardNs, long reverseNs, long forwardMadNs, long reverseMadNs) {}

    private record Result(Level timing, List<String> frames, int[] masks, int[] layout) {}

    private static ExportBenchmark.Dataset input(int width) {
        var sample = BenchmarkProfile.inputs().get(RANDOM);
        return new ExportBenchmark.Dataset(sample.label(), sample.bytes(), SAMPLE.sha256(), width, RANDOM, null);
    }

    /** Exercise both directions even when only one CPU is available for representative timings. */
    static void verify(AlgorithmPlugin plugin, int width) {
        var input = input(width);
        var serial = run(plugin, input, 1, null, false);
        var parallel = run(plugin, input, 2, serial, false);
        run(plugin, input, 1, parallel, false);
    }

    static List<Level> measure(AlgorithmPlugin plugin, int width, int maxParallelism) {
        if (maxParallelism < 1 || maxParallelism > 8)
            throw new IllegalArgumentException("Use --max-parallelism from 1 to 8.");
        var input = input(width);
        int limit = Math.min(maxParallelism, Runtime.getRuntime().availableProcessors());
        var levels = new ArrayList<Level>();
        Result serial = null;
        for (int cpus = 1; cpus <= limit; cpus *= 2) {
            var result = run(plugin, input, cpus, serial, true);
            if (serial == null) serial = result;
            levels.add(result.timing);
        }
        return List.copyOf(levels);
    }

    private static Result run(AlgorithmPlugin original, ExportBenchmark.Dataset input, int cpus,
                              Result other, boolean timed) {
        var descriptor = original.descriptor();
        try {
            return ExecutionContext.call(cpus, () -> {
                if (ExecutionContext.current().parallelism() != cpus)
                    throw new IllegalStateException("Start the export outside an existing CPU scope.");
                var plugin = SourceBuild.fresh(original);
                if (!descriptor.equals(plugin.descriptor()))
                    throw new IllegalArgumentException("Parallelism changed the descriptor.");
                return exercise(plugin, input, cpus, other, timed);
            });
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalArgumentException("Parallel check failed with " + cpus + " CPU(s).", failure);
        }
    }

    @SuppressWarnings("unchecked")
    private static Result exercise(AlgorithmPlugin plugin, ExportBenchmark.Dataset input, int cpus,
                                   Result other, boolean timed) {
        int width = input.width();
        var descriptor = plugin.descriptor();
        var settings = descriptor.resolve(Map.of());
        // Repeat the compatibility probe once even on a single-core machine to catch unstable output.
        int warmups = timed ? ExportBenchmark.WARMUPS : 1;
        int runs = timed ? ExportBenchmark.RUNS : 1;
        var samples = new ExportBenchmark.Samples();
        int[] masks = null;
        int[] layout = null;
        if (descriptor.category() == Category.CONSTRAINT) {
            var rule = (DnaConstraintPlugin<Map<String, String>, String>) plugin;
            var frames = input.split(width);
            int[] current = new int[frames.size()];
            for (int i = -warmups; i < runs; i++) {
                long start = System.nanoTime();
                for (int j = 0; j < current.length; j++) current[j] = rule.violations(settings, frames.get(j));
                samples.record(i, System.nanoTime() - start, 0, -1);
                if (masks == null) masks = current.clone();
                if (!Arrays.equals(masks, current) || other != null && !Arrays.equals(other.masks, current))
                    throw new IllegalArgumentException("Parallelism changed a constraint mask.");
            }
        } else {
            ExportBenchmark.Trial<?> trial;
            switch (descriptor.category()) {
                case FILE_ENCODER -> {
                    var file = (FileEncoderPlugin<Map<String, String>, String>) plugin;
                    var context = ExecutionContext.current();
                    int size = input.input().length;
                    trial = input.file(() -> file.open(settings, width, context::parallelism));
                    var points = file.sizingCheckpoints(settings, size);
                    layout = Arrays.copyOf(points, points.length + 2);
                    layout[points.length] = trial.bound();
                    var decoder = file.open(settings, width, context::parallelism);
                    if (other != null) {
                        String wrong = (input.inputSha256().startsWith("0") ? "1" : "0") + input.inputSha256().substring(1);
                        ContractChecks.rejects(() -> decoder.decodeFrames(size, wrong, other.frames));
                    }
                    if (decoder instanceof OrderedFrameCodec<String> ordered) {
                        layout[points.length + 1] = 1;
                        if (other != null && !Arrays.equals(input.input(), ordered.decodeChunk(size, other.frames)))
                            throw new IllegalArgumentException("Parallel chunk decoding failed.");
                    }
                }
                case ERROR_CORRECTION -> {
                    var ecc = (ErrorCorrectionPlugin<Map<String, String>, String>) plugin;
                    layout = descriptor.targets().stream().sorted()
                            .mapToInt(part -> ecc.capacity(part, width, settings)).toArray();
                    int capacity = ecc.capacity("payload", width, settings);
                    if (Arrays.stream(layout).anyMatch(size -> size < 1 || size > width))
                        throw new IllegalArgumentException("Invalid parallel data capacity.");
                    trial = input.transform(capacity, () -> ecc.codec(width, settings));
                }
                case OPTIMISATION -> {
                    var step = (DnaOptimisationPlugin<Map<String, String>, String>) plugin;
                    layout = new int[]{step.overhead(settings)};
                    trial = input.transform(width - layout[0], () -> step.codec(settings));
                }
                default -> throw new IllegalArgumentException("Invalid parallel benchmark category.");
            }
            if (other != null) {
                if (!Arrays.equals(layout, other.layout))
                    throw new IllegalArgumentException("Parallelism changed the frame layout.");
                trial.crossDecode(other.frames);
            }
            for (int i = -warmups; i < runs; i++) samples.run(trial, width, i);
            if (other != null && !other.frames.equals(samples.frames))
                throw new IllegalArgumentException("Parallelism changed the encoded frames.");
        }
        var result = samples.result(runs);
        var timing = new Level(cpus, result.forwardNs(), result.reverseNs(),
                result.stats().forwardMadNs(), result.stats().reverseMadNs());
        return new Result(timing, samples.frames, masks, layout);
    }
}
