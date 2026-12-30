package org.example;

import org.dnacontainer.sdk.ExecutionContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.dnacontainer.sdk.testing.ContractChecks.*;
import static org.junit.jupiter.api.Assertions.*;

class ExampleTest {
    @Test
    void parallelFramesHaveTheSameOrderAndRecoverBytesAcrossAllowances() throws Exception {
        byte[] bytes = new byte[16385];
        new java.util.Random(42).nextBytes(bytes);
        var codec = new ParallelFrames().open(Map.of(), 192, () -> ExecutionContext.current().parallelism());
        var expected = new ByteFrames().open(Map.of(), 192, () -> 1).encodeFrames(bytes);
        for (int cpus : List.of(1, 2, 4, 8)) {
            var frames = ExecutionContext.call(cpus, () -> codec.encodeFrames(bytes));
            assertEquals(expected, frames);
            assertArrayEquals(bytes, ExecutionContext.call(9 - cpus, () -> codec.decodeChunk(bytes.length, frames::iterator)));
        }
        ExecutionContext.call(2, () -> {
            var two = new ParallelFrames().open(Map.of(), 8, () -> 2);
            rejects(() -> two.decodeChunk(3, List.of("ACGTTGCA", "ACGTAAAC")));
            rejects(() -> two.decodeChunk(3, List.of("ACGTTGCA", "ACGXAAAA")));
            for (byte[] input : vectors(2)) roundTrip(two, 8, input);
            return null;
        });
    }

    @Test
    void orderedFrames() {
        var encoder = new ByteFrames();
        var codec = encoder.open(Map.of(), 8, () -> 1);
        assertEquals(List.of("ACGTTGCA"), codec.encodeFrames(new byte[]{27, (byte) 228}));
        for (byte[] bytes : vectors(2)) roundTrip(codec, 8, bytes);
        sizing(encoder, Map.of(), 8, 4096);
        concurrencyAndCancellation(() -> roundTrip(codec, 8, new byte[]{27, 38, 0}));
    }

    @Test
    void invalidInputAndCorruptFrames() {
        var encoder = new ByteFrames();
        rejects(() -> encoder.open(Map.of(), 7, () -> 1));
        var codec = encoder.open(Map.of(), 8, () -> 1);
        rejects(() -> codec.strandCount(-1));
        String digest = "77adfc95029e73b173f60e556f915b0cd8850848111358b1c370fb7c154e61fd";
        assertArrayEquals(new byte[]{27}, codec.decodeFrames(1, digest, List.of("ACGTAAAA")));
        rejects(() -> codec.decodeFrames(1, digest, List.of()));
        rejects(() -> codec.decodeFrames(1, digest, List.of("ACGTAAAA", "ACGTAAAA")));
        rejects(() -> codec.decodeFrames(1, digest, List.of("ACGT")));
        rejects(() -> codec.decodeFrames(1, digest, List.of("ACGTAAXA")));
        rejects(() -> codec.decodeFrames(1, digest, List.of("ACGTAAAC")));
        rejects(() -> codec.decodeFrames(1, digest, List.of("AGGTAAAA")));
    }

    @Test
    void recoveryAndExplicitFailure() {
        var ecc = new TripleCopy();
        assertEquals(2, ecc.capacity("payload", 6, Map.of()));
        rejects(() -> ecc.capacity("address", 6, Map.of()));
        rejects(() -> ecc.capacity("payload", 5, Map.of()));
        var codec = ecc.codec(6, Map.of());
        reversible(codec, "AC", 6);
        assertEquals("AAACCC", codec.encode("AC"));
        assertEquals("AC", codec.decode("ATACCG"));
        rejects(() -> codec.decode("AGTCCC"));
        rejects(() -> codec.decode("AAA"));
        concurrencyAndCancellation(() -> reversible(codec, "AC", 6));
    }

    @Test
    void transformHasNoOverhead() {
        var transform = new SwapPairs();
        var codec = transform.codec(Map.of());
        for (String value : List.of("", "A", "ACG", "ACGT"))
            reversible(codec, value, value.length() + transform.overhead(Map.of()));
        assertEquals("CATG", codec.encode("ACGT"));
        concurrencyAndCancellation(() -> reversible(codec, "ACGT", 4));
    }

    @Test
    void evaluationUsesResolvedParameters() {
        var plugin = new LengthLimit();
        flags(plugin, Map.of(), "ACGTACGT", 0);
        flags(plugin, Map.of(), "ACGTACGTA", 1);
        var config = plugin.descriptor().resolve(Map.of("limit", "3"));
        flags(plugin, config, "ACG", 0);
        flags(plugin, config, "ACGT", 1);
        rejects(() -> plugin.violations(Map.of("limit", "0"), "ACGT"));
        concurrencyAndCancellation(() -> flags(plugin, config, "ACGT", 1));
    }
}
