package org.example.ranked;

import org.apache.commons.math3.stat.ranking.NaturalRanking;
import org.apache.commons.math3.stat.ranking.TiesStrategy;

/** Rank all four-letter words by the number of equal neighbouring letters. */
final class RankedAlphabet {
    private static final String LETTERS = "ACGT";
    private static final String[] WORDS = new String[256];
    private static final byte[] VALUES = new byte[256];

    static {
        var words = new String[256];
        var repeats = new double[256];
        for (int i = 0; i < words.length; i++) {
            var word = new StringBuilder(4);
            for (int shift = 6; shift >= 0; shift -= 2) {
                char next = LETTERS.charAt((i >>> shift) & 3);
                if (!word.isEmpty() && word.charAt(word.length() - 1) == next) repeats[i]++;
                word.append(next);
            }
            words[i] = word.toString();
        }
        // The input is in alphabetical order. Sequential ties preserve this order within each score.
        double[] ranks = new NaturalRanking(TiesStrategy.SEQUENTIAL).rank(repeats);
        for (int i = 0; i < words.length; i++) {
            int value = (int) ranks[i] - 1;
            WORDS[value] = words[i];
            VALUES[i] = (byte) value;
        }
    }

    private RankedAlphabet() {}

    static String word(byte value) {
        return WORDS[Byte.toUnsignedInt(value)];
    }

    static byte value(String frame, int offset) {
        int index = 0;
        for (int j = offset; j < offset + 4; j++) {
            int digit = LETTERS.indexOf(frame.charAt(j));
            if (digit < 0) throw new IllegalArgumentException("Invalid letter.");
            index = 4 * index + digit;
        }
        return VALUES[index];
    }
}
