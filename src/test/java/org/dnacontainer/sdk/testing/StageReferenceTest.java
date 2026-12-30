package org.dnacontainer.sdk.testing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.dnacontainer.sdk.testing.ContractChecks.concurrencyAndCancellation;
import static org.junit.jupiter.api.Assertions.*;

class StageReferenceTest {
    @Test
    void correctsOneSubstitutionPerTripleWithAllPaddingLengths() {
        for (int width = 6; width <= 8; width++) {
            var encoder = StageReference.triple(width);
            var decoder = StageReference.triple(width);
            String padding = "A".repeat(width - 6);
            assertEquals("GGGTTT" + padding, encoder.encode("GT"));
            for (String triples : List.of("GGGTTT", "AGGTCT", "GAGTTC", "GGACTT"))
                assertEquals("GT", decoder.decode(triples + padding));
        }
        var codec = StageReference.triple(8);
        concurrencyAndCancellation(() -> assertEquals("GGGTTTAA", codec.encode("GT")));
        concurrencyAndCancellation(() -> assertEquals("GT", codec.decode("GGGTTTAA")));
    }

    @Test
    void rejectsMalformedTriplesAndDamagedPadding() {
        assertThrows(IllegalArgumentException.class, () -> StageReference.triple(2));
        var codec = StageReference.triple(8);
        for (String data : List.of("G", "GX", "GTA"))
            assertThrows(IllegalArgumentException.class, () -> codec.encode(data));
        for (String frame : List.of("GGGTTTA", "GGGTTTAAA", "GGNTTTAA", "ACGTTTAA", "GGGTTTAC", "GGGTTTCA"))
            assertThrows(IllegalArgumentException.class, () -> codec.decode(frame));
    }

    @Test
    void swapsPairsAndLeavesTheLastUnpairedBase() {
        var codec = StageReference.pairSwap();
        assertEquals("CATGA", codec.encode("ACGTA"));
        for (String data : List.of("", "A", "AC", "ACGTA"))
            assertEquals(data, StageReference.pairSwap().decode(codec.encode(data)));
        assertThrows(IllegalArgumentException.class, () -> codec.decode("ACX"));
        concurrencyAndCancellation(() -> assertEquals("CA", codec.encode("AC")));
    }

    @Test
    void includesBothGcBoundariesWithoutRounding() {
        for (String data : List.of("GCAAA", "GCTAG", "ACGT")) assertEquals(0, StageReference.gc(data));
        for (String data : List.of("GGAAAA", "GGCCAA", "A", "C")) assertEquals(1, StageReference.gc(data));
        assertThrows(IllegalArgumentException.class, () -> StageReference.gc(""));
        assertThrows(IllegalArgumentException.class, () -> StageReference.gc("ACGN"));
        concurrencyAndCancellation(() -> assertEquals(0, StageReference.gc("ACGT")));
    }
}
