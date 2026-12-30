package org.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.ExecutionContext;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.OrderedFrameCodec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/** The ByteFrames layout with independent frame operations and a stable output order. */
public final class ParallelFrames implements FileEncoderPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.parallel-frames", "Parallel byte frames",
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

        @Override public List<String> encodeFrames(byte[] input) {
            AlgorithmPlugin.checkCancelled();
            String[] frames = new String[strandCount(input.length)];
            // Each index owns a complete frame. Completion order cannot change its position.
            ExecutionContext.current().parallelFor(0, frames.length, i -> frames[i] = encode(input, i));
            return List.of(frames);
        }

        private String encode(byte[] input, int index) {
            int start = index * (width / 4);
            int count = Math.min(input.length - start, width / 4);
            char[] frame = new char[width];
            int position = 0;
            for (int i = 0; i < count; i++) {
                if ((i & 255) == 0) AlgorithmPlugin.checkCancelled();
                int value = input[start + i];
                for (int shift = 6; shift >= 0; shift -= 2) frame[position++] = ALPHABET.charAt((value >>> shift) & 3);
            }
            Arrays.fill(frame, position, width, 'A');
            return new String(frame);
        }

        @Override public byte[] decodeChunk(int size, Iterable<String> input) {
            AlgorithmPlugin.checkCancelled();
            // The input can be a single-use iterator. Read it once before dispatching independent writes.
            String[] frames = new String[strandCount(size)];
            int count = 0;
            for (String frame : input) {
                AlgorithmPlugin.checkCancelled();
                if (count == frames.length || frame == null || frame.length() != width)
                    throw new IllegalArgumentException("Unexpected frame.");
                frames[count++] = frame;
            }
            if (count != frames.length) throw new IllegalArgumentException("Missing frame.");
            byte[] result = new byte[size];
            ExecutionContext.current().parallelFor(0, frames.length, i -> decode(frames[i], i, result));
            return result;
        }

        private void decode(String frame, int index, byte[] result) {
            int start = index * (width / 4);
            int count = Math.min(result.length - start, width / 4);
            for (int i = 0; i < width / 4; i++) {
                if ((i & 255) == 0) AlgorithmPlugin.checkCancelled();
                int value = 0;
                for (int j = 0; j < 4; j++) {
                    int digit = ALPHABET.indexOf(frame.charAt(i * 4 + j));
                    if (digit < 0) throw new IllegalArgumentException("Invalid character.");
                    value = 4 * value + digit;
                }
                if (i < count) result[start + i] = (byte) value;
                else if (value != 0) throw new IllegalArgumentException("Invalid padding.");
            }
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
