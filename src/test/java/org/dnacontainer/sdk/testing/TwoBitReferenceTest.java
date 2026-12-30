package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.example.ByteFrames;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TwoBitReferenceTest {
    @Test
    void matchesOrderedByteFramesAtBoundariesAndForEveryByteValue() {
        for (int width : List.of(4, 8, 192, 4096)) {
            var reference = TwoBitReference.open(width);
            var example = new ByteFrames().open(Map.of(), width, () -> 1);
            for (byte[] bytes : ContractChecks.vectors(width / 4)) {
                var frames = example.encodeFrames(bytes);
                assertEquals(frames, reference.encodeFrames(bytes));
                assertEquals(frames.size(), reference.strandCount(bytes.length));
                ContractChecks.roundTrip(reference, width, bytes);
            }
        }
        var codec = TwoBitReference.open(8);
        assertEquals(List.of("ACGTTGCA", "ACGTAAAA"), codec.encodeFrames(new byte[]{27, (byte) 228, 27}));
        ContractChecks.concurrencyAndCancellation(() -> ContractChecks.roundTrip(codec, 8, new byte[]{27}));
    }

    @Test
    void rejectsMalformedFramesPaddingAndSizes() throws Exception {
        var codec = TwoBitReference.open(8);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new byte[]{27}));
        for (var frames : List.of(List.<String>of(), List.of("ACGTAAAA", "AAAAAAAA"),
                List.of("ACGTAAAC"), List.of("NCGTAAAA"), List.of("ACGTAAA"))) {
            assertThrows(IllegalArgumentException.class, () -> codec.decodeFrames(1, hash, frames));
        }
        assertThrows(IllegalArgumentException.class, () -> codec.decodeFrames(2, hash, List.of("ACGTAAAA")));
        assertThrows(IllegalArgumentException.class, () -> codec.strandCount(-1));
        assertEquals(Integer.MAX_VALUE, TwoBitReference.open(4).strandCount(Integer.MAX_VALUE));
        for (int width : List.of(0, 5, 4100))
            assertThrows(IllegalArgumentException.class, () -> TwoBitReference.open(width));
    }
}
