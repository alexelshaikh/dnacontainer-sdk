package org.example.ranked;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.OrderedFrameCodec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

record RankedCodec(int width) implements OrderedFrameCodec<String> {
    @Override public int strandCount(int size) {
        if (size < 0) throw new IllegalArgumentException("Negative byte length.");
        return size == 0 ? 0 : 1 + (size - 1) / (width / 4);
    }

    @Override public List<String> encodeFrames(byte[] data) {
        AlgorithmPlugin.checkCancelled();
        var frames = new ArrayList<String>(strandCount(data.length));
        int offset = 0;
        while (offset < data.length) {
            AlgorithmPlugin.checkCancelled();
            var frame = new StringBuilder(width);
            while (frame.length() < width && offset < data.length)
                frame.append(RankedAlphabet.word(data[offset++]));
            frames.add(frame.append("A".repeat(width - frame.length())).toString());
        }
        return List.copyOf(frames);
    }

    @Override public byte[] decodeChunk(int size, Iterable<String> frames) {
        AlgorithmPlugin.checkCancelled();
        int remaining = strandCount(size);
        byte[] result = new byte[size];
        int offset = 0;
        for (String frame : frames) {
            AlgorithmPlugin.checkCancelled();
            if (remaining-- == 0 || frame == null || frame.length() != width)
                throw new IllegalArgumentException("Unexpected frame.");
            for (int j = 0; j < width; j += 4) {
                if (offset < size) result[offset++] = RankedAlphabet.value(frame, j);
                else if (!frame.startsWith("AAAA", j)) throw new IllegalArgumentException("Invalid padding.");
            }
        }
        if (remaining != 0) throw new IllegalArgumentException("Missing frame.");
        return result;
    }

    @Override public byte[] decodeFrames(int size, String expectedHash, Iterable<String> frames) {
        byte[] data = decodeChunk(size, frames);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            if (!HexFormat.of().formatHex(digest).equals(expectedHash))
                throw new IllegalArgumentException("File verification failed.");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        return data;
    }
}
