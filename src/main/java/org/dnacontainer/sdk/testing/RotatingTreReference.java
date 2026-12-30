package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.FrameCodec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * Local comparison codec using the portable RotatingTre v1 byte codebook. Each frame
 * starts with A as the previous base and packs complete variable-length codewords.
 * The entire frame is available for payload. Direct v2 also stores an ordinal, body
 * length and CRC-8, so its stored frames use a different format.
 */
public final class RotatingTreReference implements FrameCodec<String> {
    private static final String BASES = "ACGT";
    private static final int MAX_WORD = 8;
    // rotating-tre-byte-codebook-v1.txt in unsigned byte order. The codecs module checks parity.
    private static final String[] WORDS = """
            121002 211101 202111 212201 211021 122121 212020 201101 200001 210121 211211 122122 202000 121021 121012 201102
            201202 200011 211002 210221 210020 211220 211202 122010 122101 202120 122201 212021 121102 121110 202010 121221
            202221 122221 211111 200012 200002 211011 201222 200221 201002 210021 200200 211212 211222 121200 122110 122011
            122021 122102 202102 202121 202001 122202 202022 212022 122222 212011 121111 212000 121122 2121 121001 201111
            202202 022 12021 22122 1201 112 22202 22120 2211 001 22000221 12020 1101 0111 2222 020
            21221 22000210 2201 010 102 0212 11001 0112 22000212 22001 22000200 200222 210222 211022 210112 210202
            200212 100 12022 22200 1200 111 22201 22121 2210 000 22000222 11002 1102 0110 2221 012
            21222 22000211 2202 002 101 0211 11000 0210 22000220 22002 22000201 202012 122112 212002 210201 121011
            200202 220000 121010 121000 212200 201100 121220 201110 202200 121210 202220 122210 201200 122220 201210 202210
            211110 211120 211100 200010 122000 200020 200000 200100 200110 211000 211010 200120 201220 210100 200210 210200
            210110 211020 210220 200220 210000 210010 210120 201000 201010 201020 210211 210022 201021 201011 210012 210001
            200211 210101 200122 211012 200112 200101 200022 122001 211122 211112 202211 201211 122212 202222 121211 201112
            220001 201121 212202 121222 121112 202011 121100 121020 201120 202020 122002 202122 202110 202100 122022 122012
            122111 121201 210002 210122 200201 210210 201012 210011 210102 200121 200111 200021 211121 201212 122211 202201
            212010 121120 121121 121022 202021 202002 202101 122020 121202 211200 210212 201001 201221 200102 202212 121212
            212012 121101 122200 122100 211201 201022 211001 201201 212001 202112 211221 211102 201122 210111 122120 211210
            """.strip().split("\\s+");
    private static final Node ROOT = decodeTree();

    private static final class Node {
        final Node[] next = new Node[3];
        int value = -1;
    }

    private static Node decodeTree() {
        var root = new Node();
        for (int i = 0; i < WORDS.length; i++) {
            var node = root;
            var word = WORDS[i];
            for (int j = 0; j < word.length(); j++) {
                int digit = word.charAt(j) - '0';
                if (node.next[digit] == null) node.next[digit] = new Node();
                node = node.next[digit];
            }
            node.value = i;
        }
        return root;
    }

    private final int width;

    private RotatingTreReference(int width) {
        this.width = width;
    }

    /**
     * Create a comparison codec at the same width as the candidate.
     *
     * @param width bases per frame, typically 192
     * @return an independent codec for that width
     * @throws IllegalArgumentException if the width is outside 8 to 4096 or is not a multiple of four
     */
    public static FrameCodec<String> open(int width) {
        if (width < MAX_WORD || width > 4096 || width % 4 != 0)
            throw new IllegalArgumentException("Expected a multiple of four from 8 to 4096 bases.");
        return new RotatingTreReference(width);
    }

    /**
     * Bound the frame count using the longest codeword, eight bases per byte.
     *
     * @param size input length in bytes
     * @return a content-independent upper bound, or zero for empty input
     * @throws IllegalArgumentException if the length is negative
     */
    @Override public int strandCount(int size) {
        if (size < 0) throw new IllegalArgumentException("Invalid byte length.");
        return size == 0 ? 0 : 1 + (size - 1) / (width / MAX_WORD);
    }

    /**
     * Pack each frame until the next complete codeword would exceed its width.
     *
     * @param data original object bytes
     * @return immutable list of frames in order, padded with A to the configured width
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    @Override public List<String> encodeFrames(byte[] data) {
        AlgorithmPlugin.checkCancelled();
        var frames = new ArrayList<String>(strandCount(data.length));
        char[] frame = new char[width];
        for (int offset = 0; offset < data.length;) {
            AlgorithmPlugin.checkCancelled();
            int previous = 0;
            int pos = 0;
            while (offset < data.length) {
                String word = WORDS[Byte.toUnsignedInt(data[offset])];
                if (pos + word.length() > width) break;
                for (int j = 0; j < word.length(); j++) {
                    previous = (previous + 1 + word.charAt(j) - '0') & 3;
                    frame[pos++] = BASES.charAt(previous);
                }
                offset++;
            }
            Arrays.fill(frame, pos, width, 'A');
            frames.add(new String(frame));
        }
        return List.copyOf(frames);
    }

    /**
     * Validate frame packing and codewords, then check the recovered length and SHA-256.
     *
     * @param size expected object length in bytes
     * @param expectedHash lowercase hexadecimal SHA-256 of the original bytes
     * @param frames complete frames in encoding order
     * @return the verified original bytes
     * @throws IllegalArgumentException if the frames, byte length or digest fail validation
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    @Override public byte[] decodeFrames(int size, String expectedHash, Iterable<String> frames) {
        AlgorithmPlugin.checkCancelled();
        int remaining = strandCount(size);
        var bytes = new byte[size];
        int offset = 0;
        int previousFree = 0;
        for (String frame : frames) {
            AlgorithmPlugin.checkCancelled();
            if (remaining-- == 0 || frame == null || frame.length() != width)
                throw new IllegalArgumentException("Unexpected frame.");
            // Every word contains a non-A base. The last word may still end in a single A.
            int end = width;
            while (end > 0 && frame.charAt(end - 1) == 'A') end--;
            if (end == 0) throw new IllegalArgumentException("Empty frame.");
            int previous = 0;
            int pos = 0;
            while (pos < end) {
                int start = pos;
                var node = ROOT;
                while (node.value < 0) {
                    if (pos == width) throw new IllegalArgumentException("Incomplete codeword.");
                    int current = BASES.indexOf(frame.charAt(pos++));
                    if (current < 0 || previous == current)
                        throw new IllegalArgumentException("Invalid RotatingTre transition.");
                    node = node.next[((current - previous) & 3) - 1];
                    if (node == null) throw new IllegalArgumentException("Unknown codeword.");
                    previous = current;
                }
                if (start == 0 && pos <= previousFree)
                    throw new IllegalArgumentException("Codeword fits in the preceding frame.");
                if (offset == size) throw new IllegalArgumentException("Unexpected extra byte.");
                bytes[offset++] = (byte) node.value;
            }
            previousFree = width - pos;
        }
        if (offset != size) throw new IllegalArgumentException("Incorrect byte length.");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            if (!HexFormat.of().formatHex(digest).equals(expectedHash))
                throw new IllegalArgumentException("File verification failed.");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        return bytes;
    }
}
