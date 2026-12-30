package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.ExecutionContext;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.Reversible;
import org.dnacontainer.sdk.example.ByteFrames;
import org.dnacontainer.sdk.example.LengthLimit;
import org.dnacontainer.sdk.example.SwapPairs;
import org.dnacontainer.sdk.example.TripleCopy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.*;

class ExportScalingTest {
    @Test
    void baselineKeepsItsOwnSingleCpuBudget() throws Exception {
        var rule = new DnaConstraintPlugin<Map<String, String>, String>() {
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, String> settings, String strand) {
                assertEquals(1, ExecutionContext.current().parallelism());
                return 0;
            }
        };
        ExecutionContext.call(2, () -> {
            assertEquals(12, ExportBenchmark.measure(rule, 192).size());
            assertEquals(2, ExecutionContext.current().parallelism());
            return null;
        });
    }

    @Test
    void measuresOnlyAvailableLevelsForEachCategory() {
        int available = Runtime.getRuntime().availableProcessors();
        var expected = List.of(1, 2, 4, 8).stream().filter(n -> n <= available).toList();
        assertEquals("Seeded random", ExportScaling.SAMPLE.label());
        assertEquals(16384, ExportScaling.SAMPLE.bytes());
        for (AlgorithmPlugin plugin : List.of(new ByteFrames(), new TripleCopy(), new SwapPairs(), new LengthLimit())) {
            var levels = ExportScaling.measure(plugin, 192, 8);
            assertEquals(expected, levels.stream().map(ExportScaling.Level::parallelism).toList());
            for (var level : levels) {
                assertTrue(level.forwardNs() > 0);
                assertTrue(level.forwardMadNs() >= 0 && level.forwardMadNs() <= level.forwardNs());
                assertEquals(plugin instanceof LengthLimit, level.reverseNs() == 0);
                assertTrue(level.reverseMadNs() >= 0 && level.reverseMadNs() <= level.reverseNs());
            }
        }
        assertEquals(available == 1 ? 1 : 2, ExportScaling.measure(new LengthLimit(), 128, 3).size());
        assertEquals(1, ExecutionContext.current().parallelism());
    }

    @Test
    void rejectsChangesToLayoutFramesMasksAndCrossDecodingEvenWithOnlyOneAvailableCpu() {
        for (var broken : List.of(new ChangedCount(), new DamagedDecoder(), new ChangedCapacity(),
                new ChangedFrames(), new ChangedMask())) {
            var failure = assertThrows(IllegalArgumentException.class, () -> ExportChecks.run(broken, 192));
            assertTrue(failure.getMessage().contains("Parallel output and cross-decoding"), failure::getMessage);
            assertTrue(failure.getMessage().contains("2 CPU"), failure::getMessage);
            assertEquals(1, ExecutionContext.current().parallelism());
        }
    }

    @Test
    void commandLineCapLimitsTimingsButNeverSkipsCompatibilityOrReplacesAnEarlierExport(@TempDir Path temp)
            throws Exception {
        Path source = temp.resolve("LengthLimit.java");
        var fixture = Files.readString(Path.of("src/test/java/org/dnacontainer/sdk/example/LengthLimit.java"));
        // The freshly compiled source and SDK must observe the same host context.
        String program = fixture.replace("AlgorithmPlugin.checkCancelled();", """
                AlgorithmPlugin.checkCancelled();
                var context = org.dnacontainer.sdk.ExecutionContext.current();
                int[] seen = new int[2];
                context.parallelFor(0, 2, i -> seen[i] = 1);
                if (seen[0] + seen[1] != 2) throw new IllegalStateException();
                """);
        Files.writeString(source, program);
        Path output = temp.resolve("submission.json");
        var command = new String[]{source.toString(), "--max-parallelism", "1", "--output", output.toString()};
        assertEquals(0, SubmissionExport.exportCommand(command));
        String valid = Files.readString(output);
        assertTrue(valid.contains("Parallel output and cross-decoding"));
        assertTrue(valid.contains("\\\"scaling\\\":[{\\\"parallelism\\\":1,"));
        assertFalse(valid.contains("\\\"parallelism\\\":2"));
        Files.writeString(source, program.replace("int[] seen", "if (context.parallelism() > 1) return 2; int[] seen"));
        assertEquals(1, SubmissionExport.exportCommand(command));
        for (String invalid : List.of("0", "9", "unlimited")) {
            command[2] = invalid;
            assertEquals(1, SubmissionExport.exportCommand(command));
        }
        assertEquals(valid, Files.readString(output));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).maxParallelism(0));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).maxParallelism(9));
    }

    public static class ChangedCount implements FileEncoderPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new ByteFrames().descriptor(); }
        public int[] sizingCheckpoints(Map<String, String> settings, int limit) {
            return ExecutionContext.current().parallelism() == 1 ? new int[]{limit} : new int[]{1, limit};
        }
        public FrameCodec<String> open(Map<String, String> settings, int width, IntSupplier parallelism) {
            assertEquals(ExecutionContext.current().parallelism(), parallelism.getAsInt());
            return new ByteFrames().open(settings, width, parallelism);
        }
    }

    public static class DamagedDecoder extends ExportChecksTest.FilePlugin {
        @Override public FrameCodec<String> open(Map<String, String> settings, int width, IntSupplier parallelism) {
            var delegate = super.open(settings, width, parallelism);
            if (parallelism.getAsInt() == 1) return delegate;
            return new FrameCodec<>() {
                public int strandCount(int size) { return delegate.strandCount(size); }
                public List<String> encodeFrames(byte[] bytes) { return delegate.encodeFrames(bytes); }
                public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
                    var bytes = delegate.decodeFrames(size, hash, frames);
                    bytes[0] ^= 1;
                    return bytes;
                }
            };
        }
    }

    public static class ChangedCapacity implements ErrorCorrectionPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new TripleCopy().descriptor(); }
        public int capacity(String part, int width, Map<String, String> settings) {
            return width / 3 - (ExecutionContext.current().parallelism() - 1);
        }
        public Reversible<String> codec(int width, Map<String, String> settings) {
            return new TripleCopy().codec(width, settings);
        }
    }

    public static class ChangedFrames implements DnaOptimisationPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new SwapPairs().descriptor(); }
        public int overhead(Map<String, String> settings) { return 1; }
        public Reversible<String> codec(Map<String, String> settings) {
            return new Reversible<>() {
                public String encode(String input) {
                    AlgorithmPlugin.checkCancelled();
                    return input + (ExecutionContext.current().parallelism() == 1 ? "A" : "C");
                }
                public String decode(String encoded) {
                    AlgorithmPlugin.checkCancelled();
                    return encoded.substring(0, encoded.length() - 1);
                }
            };
        }
    }

    public static class ChangedMask implements DnaConstraintPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new LengthLimit().descriptor(); }
        public int violations(Map<String, String> settings, String strand) {
            AlgorithmPlugin.checkCancelled();
            return ExecutionContext.current().parallelism(); // Same flagged count, different rule bit.
        }
    }
}
