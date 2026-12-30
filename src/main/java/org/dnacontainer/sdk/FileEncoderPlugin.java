package org.dnacontainer.sdk;

import java.util.function.IntSupplier;

/**
 * Factory for codecs that store a {@code file} and optionally UTF-8 {@code text} as frames.
 * Ordered encoders for DNAContainer workspaces require both targets and an {@link OrderedFrameCodec}.
 *
 * @param <C> resolved settings, {@code Map<String, String>} for submissions
 * @param <S> frame representation, {@code String} for submissions
 */
public interface FileEncoderPlugin<C, S> extends AlgorithmPlugin {
    /**
     * Open a codec for the available frame width. Independent instances with the same format,
     * settings and width must read each other's frames. Keep concurrent work within the supplied
     * parallelism limit, which may change during a call.
     *
     * @param settings resolved plugin settings
     * @param frameBases bases per frame after host overhead
     * @param parallelism current upper bound on parallel work
     * @return a codec configured for the requested width and settings
     * @throws IllegalArgumentException if the width or settings are unsupported
     */
    FrameCodec<S> open(C settings, int frameBases, IntSupplier parallelism);

    /**
     * Divide byte lengths from zero through {@code limit} into intervals where
     * {@link FrameCodec#strandCount(int)} never decreases. End an interval immediately
     * before each drop. For example, a drop at byte 257 with a limit of 1024 requires
     * endpoints 256 and 1024 if there are no other drops.
     *
     * @param settings resolved plugin settings
     * @param limit largest byte length to cover, inclusive
     * @return strictly increasing inclusive endpoints ending at {@code limit}, or
     *         {@code [0]} for a zero-byte limit
     * @throws IllegalArgumentException if the limit is negative or the requested range or settings are unsupported
     */
    int[] sizingCheckpoints(C settings, int limit);
}
