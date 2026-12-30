package org.dnacontainer.sdk;

/**
 * Fixed-rate ordered frames for the isolated file encoder protocol, version 1.
 * DNAContainer workspaces require format version 1, both Classic and Native, both file and text
 * targets, and the settings resolved by the descriptor. A frame width is a multiple of four from 4 through
 * 16,384 bases. Full frames hold exactly
 * {@code width / 4} bytes. The final frame retains the same width. Return the exact
 * number of frames from {@link #strandCount(int)}, rounding up and using zero for
 * empty input. The plugin supplies one sizing checkpoint at the requested limit.
 *
 * <p>The host supplies frames in order and splits large objects at frame boundaries
 * into batches of at most 512 KiB and 65,536 frames.
 * Encoding each chunk must yield the same frames as encoding those bytes in the
 * original object. Calls may use separate plugin instances.
 *
 * @param <S> frame representation, {@code String} for submissions
 */
public interface OrderedFrameCodec<S> extends FrameCodec<S> {
    /**
     * Validate and decode an independent batch. The caller must check the length and
     * SHA-256 of the assembled object before use. For a standalone object call
     * {@link #decodeFrames(int, String, Iterable)} with its expected digest.
     *
     * @param originalBytes expected byte length of this chunk
     * @param frames exactly the ordered frames for this chunk
     * @return the chunk bytes without padding
     * @throws IllegalArgumentException if the length, frame count or frame contents are invalid
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    byte[] decodeChunk(int originalBytes, Iterable<S> frames);
}
