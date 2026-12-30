package org.example.ranked;

import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.OrderedFrameCodec;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/** Educational ordered encoder with a fixed table of four-letter words. */
public final class RankedFrames implements FileEncoderPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.ranked-frames", "Ranked frames",
            Category.FILE_ENCODER, 1, "1.0.0", Set.of("classic", "native"), Set.of("file", "text"), List.of(), false);

    @Override public Descriptor descriptor() { return DESCRIPTION; }

    @Override
    public OrderedFrameCodec<String> open(Map<String, String> settings, int frameBases, IntSupplier parallelism) {
        DESCRIPTION.resolve(settings);
        if (frameBases < 4 || frameBases % 4 != 0)
            throw new IllegalArgumentException("Frame width must be a positive multiple of four.");
        return new RankedCodec(frameBases);
    }

    @Override
    public int[] sizingCheckpoints(Map<String, String> settings, int limit) {
        DESCRIPTION.resolve(settings);
        if (limit < 0) throw new IllegalArgumentException("Negative size limit.");
        return new int[]{limit};
    }
}
