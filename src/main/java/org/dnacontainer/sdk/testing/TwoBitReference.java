package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.FrameCodec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** Ordered payloads, most significant pair first. 00, 01, 10 and 11 map to A, C, G and T. */
final class TwoBitReference implements FrameCodec<String> {
    private static final String BASES = "ACGT";
    private final int width;

    private TwoBitReference(int width) {
        this.width = width;
    }

    static FrameCodec<String> open(int width) {
        if (width < 4 || width > 4096 || width % 4 != 0)
            throw new IllegalArgumentException("Expected a multiple of four from 4 to 4096 bases.");
        return new TwoBitReference(width);
    }

    @Override public int strandCount(int size) {
        if (size < 0) throw new IllegalArgumentException("Invalid byte length.");
        return size == 0 ? 0 : 1 + (size - 1) / (width / 4);
    }

    @Override public List<String> encodeFrames(byte[] data) {
        AlgorithmPlugin.checkCancelled();
        var frames = new ArrayList<String>(strandCount(data.length));
        char[] frame = new char[width];
        for (int offset = 0; offset < data.length;) {
            AlgorithmPlugin.checkCancelled();
            int pos = 0;
            while (offset < data.length && pos < width) {
                int value = Byte.toUnsignedInt(data[offset++]);
                for (int shift = 6; shift >= 0; shift -= 2)
                    frame[pos++] = BASES.charAt((value >>> shift) & 3);
            }
            Arrays.fill(frame, pos, width, 'A');
            frames.add(new String(frame));
        }
        return List.copyOf(frames);
    }

    @Override public byte[] decodeFrames(int size, String expectedHash, Iterable<String> frames) {
        AlgorithmPlugin.checkCancelled();
        int remaining = strandCount(size);
        var bytes = new byte[size];
        int offset = 0;
        for (String frame : frames) {
            AlgorithmPlugin.checkCancelled();
            if (remaining-- == 0 || frame == null || frame.length() != width)
                throw new IllegalArgumentException("Unexpected frame.");
            for (int pos = 0; pos < width; pos += 4) {
                int value = 0;
                for (int j = 0; j < 4; j++) {
                    int digit = BASES.indexOf(frame.charAt(pos + j));
                    if (digit < 0) throw new IllegalArgumentException("Invalid base.");
                    value = (value << 2) | digit;
                }
                if (offset < size) bytes[offset++] = (byte) value;
                else if (value != 0) throw new IllegalArgumentException("Invalid padding.");
            }
        }
        if (remaining != 0) throw new IllegalArgumentException("Missing frame.");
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
