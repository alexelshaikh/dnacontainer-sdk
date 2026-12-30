package org.dnacontainer.sdk.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.OrderedFrameCodec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/** Educational digital format. Frames must be supplied in order, exactly once. */
public final class ByteFrames implements FileEncoderPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.byte-frames", "Ordered byte frames",
            Category.FILE_ENCODER, 1, "1.0.0", Set.of("classic", "native"), Set.of("file", "text"), List.of(), false);

    @Override public Descriptor descriptor() { return DESCRIPTION; }

    @Override
    public OrderedFrameCodec<String> open(Map<String, String> settings, int frameBases, IntSupplier parallelism) {
        DESCRIPTION.resolve(settings);
        if (frameBases < 4 || frameBases % 4 != 0)
            throw new IllegalArgumentException("The frame width must be a positive multiple of four.");
        return new Ordered(frameBases);
    }

    @Override
    public int[] sizingCheckpoints(Map<String, String> settings, int limit) {
        DESCRIPTION.resolve(settings);
        if (limit < 0) throw new IllegalArgumentException("Invalid size limit.");
        return new int[]{limit};
    }

    private record Ordered(int width) implements OrderedFrameCodec<String> {
        private static final String ALPHABET = "ACGT";

        @Override public int strandCount(int size) {
            if (size < 0) throw new IllegalArgumentException("Invalid byte length.");
            return size == 0 ? 0 : 1 + (size - 1) / (width / 4);
        }

        @Override public List<String> encodeFrames(byte[] data) {
            AlgorithmPlugin.checkCancelled();
            var frames = new ArrayList<String>(strandCount(data.length));
            var buffer = new StringBuilder(width);
            for (byte value : data) {
                AlgorithmPlugin.checkCancelled();
                for (int shift = 6; shift >= 0; shift -= 2) buffer.append(ALPHABET.charAt((value >>> shift) & 3));
                if (buffer.length() == width) {
                    frames.add(buffer.toString());
                    buffer.setLength(0);
                }
            }
            if (!buffer.isEmpty()) frames.add(buffer + "A".repeat(width - buffer.length()));
            return List.copyOf(frames);
        }

        @Override public byte[] decodeChunk(int size, Iterable<String> frames) {
            AlgorithmPlugin.checkCancelled();
            int remaining = strandCount(size);
            byte[] result = new byte[size];
            int i = 0;
            for (String frame : frames) {
                AlgorithmPlugin.checkCancelled();
                if (remaining-- == 0 || frame.length() != width)
                    throw new IllegalArgumentException("Unexpected frame.");
                int value = 0;
                for (int j = 0; j < width; j++) {
                    int digit = ALPHABET.indexOf(frame.charAt(j));
                    if (digit < 0) throw new IllegalArgumentException("Invalid character.");
                    value = 4 * value + digit;
                    if (j % 4 == 3) {
                        if (i < size) result[i++] = (byte) value;
                        else if (value != 0) throw new IllegalArgumentException("Invalid padding.");
                        value = 0;
                    }
                }
            }
            if (remaining != 0) throw new IllegalArgumentException("Missing frame.");
            return result;
        }

        @Override public byte[] decodeFrames(int size, String expectedHash, Iterable<String> frames) {
            byte[] result = decodeChunk(size, frames);
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(result);
                if (!HexFormat.of().formatHex(digest).equals(expectedHash))
                    throw new IllegalArgumentException("File verification failed.");
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
            return result;
        }
    }
}
