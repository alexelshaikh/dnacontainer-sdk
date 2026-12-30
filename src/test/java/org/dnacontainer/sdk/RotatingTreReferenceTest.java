package org.dnacontainer.sdk;

import org.dnacontainer.sdk.testing.ContractChecks;
import org.dnacontainer.sdk.testing.RotatingTreReference;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RotatingTreReferenceTest {
    @Test
    void packsWholeWordsAndRestartsEachRotation() {
        var codec = RotatingTreReference.open(8);
        assertEquals(List.of("GCTACAAA", "CATATGAA"), codec.encodeFrames(new byte[]{0, 'A', 'A'}));
        for (int width : List.of(8, 12, 192, 4096)) {
            var reference = RotatingTreReference.open(width);
            for (byte[] bytes : ContractChecks.vectors(width / 8))
                ContractChecks.roundTrip(reference, width, bytes);
        }
        ContractChecks.concurrencyAndCancellation(() -> ContractChecks.roundTrip(codec, 8, new byte[]{0, 'A', 'A'}));
    }

    @Test
    void sizeBoundCoversLongestWordsAndActualCountDependsOnContent() {
        var codec = RotatingTreReference.open(192);
        var data = new byte[25];
        assertEquals(2, codec.strandCount(data.length));
        Arrays.fill(data, (byte) 'J');
        assertEquals(2, codec.encodeFrames(data).size());
        Arrays.fill(data, (byte) 'A');
        assertEquals(1, codec.encodeFrames(data).size());
        assertEquals(Integer.MAX_VALUE, RotatingTreReference.open(8).strandCount(Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> codec.strandCount(-1));
        for (int width : List.of(4, 9, 4100))
            assertThrows(IllegalArgumentException.class, () -> RotatingTreReference.open(width));
    }

    @Test
    void rejectsMalformedFramesAndNonGreedySplitsEvenWithTheRightHash() throws Exception {
        var codec = RotatingTreReference.open(8);
        byte[] bytes = {'A', 'A'};
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        for (var frames : List.of(List.of("CATAAAAA", "CATAAAAA"), List.of("CATATGAA", "AAAAAAAA"),
                List.of("CATATGTA"), List.of("CAAATGAA"), List.of("CATATGNA"), List.of("CATATGA"))) {
            assertThrows(IllegalArgumentException.class, () -> codec.decodeFrames(2, hash, frames));
        }
        var valid = codec.encodeFrames(bytes);
        for (int size : List.of(1, 3))
            assertThrows(IllegalArgumentException.class, () -> codec.decodeFrames(size, hash, valid));
    }
}
