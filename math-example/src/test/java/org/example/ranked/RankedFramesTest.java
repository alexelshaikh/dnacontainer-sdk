package org.example.ranked;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.dnacontainer.sdk.testing.ContractChecks.*;
import static org.junit.jupiter.api.Assertions.*;

class RankedFramesTest {
    private final RankedFrames encoder = new RankedFrames();

    @Test
    void ranksAllWordsInAStableOrder() {
        var expected = new ArrayList<String>();
        for (char a : "ACGT".toCharArray())
            for (char b : "ACGT".toCharArray())
                for (char c : "ACGT".toCharArray())
                    for (char d : "ACGT".toCharArray())
                        expected.add("" + a + b + c + d);
        expected.sort(Comparator.comparingInt(word -> {
            int repeats = 0;
            for (int i = 1; i < word.length(); i++) if (word.charAt(i) == word.charAt(i - 1)) repeats++;
            return repeats;
        }));
        var codec = encoder.open(Map.of(), 4, () -> 1);
        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++) all[i] = (byte) i;
        assertEquals(expected, codec.encodeFrames(all));
        assertArrayEquals(all, codec.decodeChunk(all.length, expected));
    }

    @Test
    void chunksAreIndependentAndPaddingIsUnambiguous() {
        var codec = encoder.open(Map.of(), 8, () -> 1);
        // AAAA is both a valid codeword and the final padding. The byte count distinguishes them.
        byte[] data = {0, 1, (byte) 252};
        var frames = codec.encodeFrames(data);
        assertEquals(List.of("ACACACAG", "AAAAAAAA"), frames);
        assertArrayEquals(data, codec.decodeChunk(3, frames));
        assertArrayEquals(new byte[]{(byte) 252}, codec.decodeChunk(1, frames.subList(1, 2)));
        assertEquals(frames.subList(1, 2), codec.encodeFrames(new byte[]{(byte) 252}));
    }

    @Test
    void coversFrameBoundariesDigestChecksAndCancellation() {
        for (int width : new int[]{4, 8, 116, 128, 192, 16384}) {
            var codec = encoder.open(Map.of(), width, () -> 1);
            for (var input : vectors(width / 4)) roundTrip(codec, width, input);
            sizing(encoder, Map.of(), width, 4096);
        }
        var codec = encoder.open(Map.of(), 8, () -> 1);
        concurrencyAndCancellation(() -> roundTrip(codec, 8, new byte[]{27, 38, 0}));
    }

    @Test
    void rejectsMalformedFramesAndLengths() {
        rejects(() -> encoder.open(Map.of(), 7, () -> 1));
        var codec = encoder.open(Map.of(), 8, () -> 1);
        rejects(() -> codec.strandCount(-1));
        rejects(() -> codec.decodeChunk(1, List.of()));
        rejects(() -> codec.decodeChunk(1, List.of("ACACAAAA", "ACACAAAA")));
        rejects(() -> codec.decodeChunk(1, List.of("ACAC")));
        rejects(() -> codec.decodeChunk(1, List.of("AXACAAAA")));
        rejects(() -> codec.decodeChunk(1, List.of("ACACAAAC")));
    }
}
