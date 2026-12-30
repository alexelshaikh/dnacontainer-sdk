package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.example.LengthLimit;
import org.dnacontainer.sdk.testing.ExportBenchmark.Reference;
import org.dnacontainer.sdk.testing.ExportBenchmark.Stats;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.dnacontainer.sdk.testing.ExportBenchmark.repeat;
import static org.junit.jupiter.api.Assertions.*;

class BenchmarkStabilityTest {
    private static Reference trial(long forward, long reverse, long forwardMad, long reverseMad) {
        return new Reference(5, forward, reverse, new Stats(1, 200, 0, 200, 0, forwardMad, reverseMad));
    }

    @Test
    void retriesOnlyAboveTheRelativeNoiseThresholdForAnyTimedDirection() {
        var stable = trial(100, 100, 15, 15);
        var noisyForward = trial(100, 100, 16, 0);
        var noisyReverse = trial(100, 100, 0, 16);
        assertFalse(repeat(stable, stable, stable, null));
        assertTrue(repeat(noisyForward, stable, null, null));
        assertTrue(repeat(stable, noisyReverse, null, null));
        assertTrue(repeat(stable, stable, noisyForward, null));
        assertTrue(repeat(stable, null, noisyReverse, null));
    }

    @Test
    void comparesOnlyApplicablePrimaryRatiosAndIgnoresMissingOrInvalidClaims() {
        var measured = trial(100, 100, 0, 0);
        double[] claim = {1, 1};
        assertFalse(repeat(measured, trial(120, 80, 0, 0), null, claim));
        assertFalse(repeat(measured, trial(8, 12, 0, 0), null, new double[]{0.1, 0.1}));
        assertTrue(repeat(measured, trial(121, 100, 0, 0), null, claim));
        assertTrue(repeat(measured, trial(100, 79, 0, 0), null, claim));
        assertFalse(repeat(measured, null, trial(200, 200, 0, 0), claim));
        assertFalse(repeat(measured, measured, null, new double[]{0, 0}));
        assertFalse(repeat(measured, measured, null, new double[]{Double.NaN, Double.POSITIVE_INFINITY}));
        assertFalse(repeat(measured, measured, null, new double[]{-5, -1}));
        assertFalse(repeat(measured, measured, null, new double[]{99}));
        var constraint = trial(100, 0, 0, 0);
        assertFalse(repeat(constraint, constraint, null, new double[]{1, 99}));
    }

    @Test
    void includesEveryOriginalMeasurementEvenWhenAllAdditionalSamplesAreFaster() {
        var samples = new ExportBenchmark.Samples();
        samples.record(-1, 9999, 9999, -1);
        for (int i = 0; i < 7; i++) samples.record(i, 1000 + i, 21 - i, i);
        assertEquals(1003, samples.result(7).forwardNs());
        samples.record(-1, 9999, 9999, -1);
        for (int i = 7; i < 21; i++) samples.record(i, i - 6, 21 - i, i);
        var result = samples.result(21);
        assertEquals(11, result.forwardNs());
        assertEquals(11, result.reverseNs());
        assertEquals(new Stats(1, 1006, 1, 21, 10, 7, 5), result.stats());
    }

    private static double[][] forceRetry() {
        var claims = new double[BenchmarkProfile.samples().size()][2];
        for (var claim : claims) claim[0] = 1e-100;
        return claims;
    }

    @Test
    void mismatchedClaimsGetExactlyOneRetryWithFreshWarmupsAndTheSameInputs() {
        assertEquals(12, ExportBenchmark.WARMUPS);
        assertEquals(7, ExportBenchmark.RUNS);
        var rule = new DnaConstraintPlugin<Map<String, String>, String>() {
            int calls;
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, String> settings, String strand) {
                calls++;
                return 1;
            }
        };
        var rows = ExportBenchmark.measure(rule, 192, forceRetry());
        assertEquals(12, rows.size());
        for (var row : rows) {
            assertEquals(3, row.batches());
            assertEquals(row.frames(), row.flagged());
            assertEquals(0, row.reverseNs());
            assertEquals(0, row.stats().reverseMadNs());
        }
        assertEquals(45 * rows.stream().mapToInt(ExportBenchmark.Row::frames).sum(), rule.calls);
    }

    @Test
    void checksForInconsistentOutputThroughTheFinalAdditionalRun() {
        int last = 45 * 86;
        var rule = new DnaConstraintPlugin<Map<String, String>, String>() {
            int calls;
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, String> settings, String strand) {
                return ++calls == last ? 1 : 0;
            }
        };
        assertThrows(IllegalArgumentException.class, () -> ExportBenchmark.measure(rule, 192, forceRetry()));
        assertEquals(last, rule.calls);
    }
}
