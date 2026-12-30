package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.Reversible;
import org.dnacontainer.sdk.example.ByteFrames;
import org.dnacontainer.sdk.example.LengthLimit;
import org.dnacontainer.sdk.example.SwapPairs;
import org.dnacontainer.sdk.example.TripleCopy;
import org.dnacontainer.sdk.testing.ExportBenchmark.Row;
import org.dnacontainer.sdk.testing.ExportBenchmark.Stats;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.*;

class ExportBenchmarkTest {
    @Test
    void fileComparisonUsesActualCountsForAllThreeCodecsAndTheSameInputs() {
        var rows = ExportBenchmark.measure(new ByteFrames(), 192);
        assertEquals(List.of("All byte values", "Zeros", "Seeded random"),
                rows.stream().limit(3).map(Row::dataset).toList());
        var inputs = BenchmarkProfile.inputs();
        assertEquals(inputs.size(), rows.size());
        var codec = RotatingTreReference.open(192);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            assertEquals(new BenchmarkProfile.Sample(row.dataset(), row.bytes(), row.inputSha256()),
                    BenchmarkProfile.samples().get(i));
            assertEquals((row.bytes() + 47) / 48, row.frames());
            assertEquals(192L * row.frames(), row.bases());
            assertEquals(-1, row.flagged());
            assertEquals("Rejected", row.fault());
            assertEquals(codec.encodeFrames(inputs.get(i).bytes()).size(), row.referenceFrames());
            assertTrue(row.forwardNs() > 0 && row.reverseNs() > 0);
            assertTrue(row.referenceForwardNs() > 0 && row.referenceReverseNs() > 0);
            checkStats(row.stats(), row.forwardNs(), row.reverseNs());
            checkStats(row.referenceStats(), row.referenceForwardNs(), row.referenceReverseNs());
            checkTwoBit(row);
        }
        for (Row row : ExportBenchmark.measure(new ByteFrames(), 4)) {
            noPrimary(row);
            assertEquals(row.bytes(), row.frames());
            checkTwoBit(row);
        }
    }

    private static void checkTwoBit(Row row) {
        var secondary = row.secondary();
        assertNotNull(secondary);
        assertEquals(row.frames(), secondary.frames());
        assertTrue(secondary.reverseNs() > 0);
        checkStats(secondary.stats(), secondary.forwardNs(), secondary.reverseNs());
    }

    private static void checkStats(Stats stats, long forward, long reverse) {
        assertNotNull(stats);
        assertTrue(stats.forwardMinNs() > 0 && stats.forwardMinNs() <= forward && forward <= stats.forwardMaxNs());
        assertTrue(stats.reverseMinNs() <= reverse && reverse <= stats.reverseMaxNs());
        assertEquals(reverse == 0, stats.reverseMinNs() == 0);
        assertEquals(reverse == 0, stats.reverseMaxNs() == 0);
        assertTrue(stats.allocatedBytes() >= -1);
        assertTrue(stats.forwardMadNs() >= 0 && stats.forwardMadNs() <= Math.min(
                forward - stats.forwardMinNs(), stats.forwardMaxNs() - forward));
        assertTrue(stats.reverseMadNs() >= 0 && stats.reverseMadNs() <= Math.min(
                reverse - stats.reverseMinNs(), stats.reverseMaxNs() - reverse));
    }

    @Test
    void medianAbsoluteDeviationIgnoresOneOutlierAndKeepsNanosecondUnits() {
        assertEquals(2, ExportBenchmark.mad(new long[]{1, 2, 4, 5, 6, 7, 1000000}));
        assertEquals(0, ExportBenchmark.mad(new long[]{0, 0, 0, 0, 0, 0, 0}));
        assertEquals(1, ExportBenchmark.mad(new long[]{1, 1, 1, 2, 3, 5, 6}));
    }

    @Test
    void decoderGetsNoStateFromEncoding() {
        var plugin = new FileEncoderPlugin<Map<String, String>, String>() {
            int instances;
            public Descriptor descriptor() { return new ByteFrames().descriptor(); }
            public int[] sizingCheckpoints(Map<String, String> settings, int limit) { return new int[]{limit}; }
            public FrameCodec<String> open(Map<String, String> settings, int width, IntSupplier parallelism) {
                var delegate = new ByteFrames().open(settings, width, parallelism);
                instances++;
                return new FrameCodec<>() {
                    boolean encoded;
                    public int strandCount(int size) { return delegate.strandCount(size); }
                    public List<String> encodeFrames(byte[] input) {
                        encoded = true;
                        return delegate.encodeFrames(input);
                    }
                    public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
                        assertFalse(encoded);
                        return delegate.decodeFrames(size, hash, frames);
                    }
                };
            }
        };
        var rows = ExportBenchmark.measure(plugin, 192);
        assertEquals(2 * rows.size(), plugin.instances);
        for (Row row : rows) {
            long allocated = row.stats().allocatedBytes();
            if (allocated != -1) assertTrue(allocated >= row.bytes());
        }
    }

    @Test
    void reportsRecoveryAndReadOnlyEvaluationSeparately() {
        for (var plugin : List.of(new TripleCopy(), new SwapPairs(), new LengthLimit())) {
            for (Row row : ExportBenchmark.measure(plugin, 192)) {
                assertEquals(row.frames(), row.referenceFrames());
                checkStats(row.referenceStats(), row.referenceForwardNs(), row.referenceReverseNs());
                assertNull(row.secondary());
                checkStats(row.stats(), row.forwardNs(), row.reverseNs());
                boolean rule = plugin instanceof LengthLimit;
                assertEquals(rule ? row.frames() : -1, row.flagged());
                assertEquals(rule ? "N/A" : plugin instanceof TripleCopy ? "Recovered" : "Undetected", row.fault());
                assertEquals(rule, row.reverseNs() == 0);
                assertEquals(rule, row.referenceReverseNs() == 0);
                assertTrue(row.forwardNs() > 0);
                int capacity = plugin instanceof TripleCopy ? 64 : 192;
                assertEquals((row.bytes() * 4 + capacity - 1) / capacity, row.frames());
                assertEquals(192L * row.frames(), row.bases());
            }
        }
    }

    @Test
    void eccReferenceUsesItsOwnCapacityIncludingRemainderPadding() {
        var noProtection = new ErrorCorrectionPlugin<Map<String, String>, String>() {
            public Descriptor descriptor() { return new TripleCopy().descriptor(); }
            public int capacity(String part, int width, Map<String, String> settings) { return width; }
            public Reversible<String> codec(int width, Map<String, String> settings) {
                return new Reversible<>() {
                    public String encode(String input) { return input; }
                    public String decode(String encoded) { return encoded; }
                };
            }
        };
        for (Row row : ExportBenchmark.measure(noProtection, 128)) {
            assertEquals((4 * row.bytes() + 127) / 128, row.frames());
            assertEquals((4 * row.bytes() + 41) / 42, row.referenceFrames());
            assertEquals("Undetected", row.fault());
        }
    }

    private static void noPrimary(Row row) {
        assertEquals(0, row.referenceFrames());
        assertEquals(0, row.referenceForwardNs());
        assertEquals(0, row.referenceReverseNs());
        assertNull(row.referenceStats());
    }

    @Test
    void evaluatesEveryFrameInAllBatchesWithResolvedDefaultsAndCountsFramesWithAnyFlags() {
        var rule = new DnaConstraintPlugin<Map<String, String>, String>() {
            int calls;
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, String> settings, String strand) {
                assertEquals("8", settings.get("limit"));
                calls++;
                return strand.startsWith("A") ? 3 : 0;
            }
        };
        var rows = ExportBenchmark.measure(rule, 192);
        assertEquals(rows.stream().mapToInt(row -> (row.batches() == 1 ? 19 : 45) * row.frames()).sum(), rule.calls);
        assertEquals(22, rows.get(0).flagged());
        assertEquals(86, rows.get(1).flagged());
    }

    @Test
    void splitsInsideBytesAndChecksEveryRoundTripIncludingTheLast() {
        int last = 86 * (ExportBenchmark.WARMUPS + ExportBenchmark.RUNS);
        var step = new DnaOptimisationPlugin<Map<String, String>, String>() {
            int decoded;
            public Descriptor descriptor() { return new SwapPairs().descriptor(); }
            public int overhead(Map<String, String> settings) { return 1; }
            public Reversible<String> codec(Map<String, String> settings) {
                return new Reversible<>() {
                    boolean usedForEncoding;
                    public String encode(String input) {
                        usedForEncoding = true;
                        return input + "T";
                    }
                    public String decode(String encoded) {
                        assertFalse(usedForEncoding);
                        decoded++;
                        if (decoded == 1) assertTrue(encoded.startsWith("AAAAAAACAAAGAAAT"));
                        if (decoded == 86) assertTrue(encoded.endsWith("TTTT" + "A".repeat(42) + "T"));
                        return decoded == last ? "" : encoded.substring(0, 191);
                    }
                };
            }
        };
        assertThrows(IllegalArgumentException.class, () -> ExportBenchmark.measure(step, 192));
        assertEquals(last, step.decoded);
    }
}
