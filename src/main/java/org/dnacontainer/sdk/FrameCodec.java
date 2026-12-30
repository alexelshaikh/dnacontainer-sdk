package org.dnacontainer.sdk;

import java.util.List;

/**
 * Fixed-width frames for one complete digital object per call. Document ordering requirements
 * and how the decoder handles missing, duplicate and damaged frames. For community submissions,
 * identical inputs and settings must yield identical frames across calls and instances.
 * A fresh instance must be able to decode. Concurrent calls may share the same codec.
 *
 * @param <S> frame representation, {@code String} over A, C, G and T for submissions
 */
public interface FrameCodec<S> {
    /**
     * Estimate required frames before the contents are available. Include every frame
     * the codec may produce, including redundancy. Check arithmetic for overflow.
     *
     * @param originalBytes byte length of the complete object
     * @return a nonnegative upper bound valid for every input of this length
     * @throws IllegalArgumentException if the length is negative or unsupported
     */
    int strandCount(int originalBytes);

    /**
     * Encode one object without modifying the input. Supply full-width frames even
     * when the final frame holds only part of its data capacity.
     *
     * @param bytes original object bytes
     * @return complete frames in decoder order, at most {@link #strandCount(int)} in number
     * @throws IllegalArgumentException if the object cannot be represented
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    List<S> encodeFrames(byte[] bytes);

    /**
     * Recover a complete object. Verify both the byte length and SHA-256 of the recovered
     * bytes before returning, including for empty input. Reject any unrecoverable damage.
     *
     * @param originalBytes expected object length in bytes
     * @param sha256 expected digest of the original bytes as 64 lowercase hexadecimal digits
     * @param frames frames supplied according to the codec's ordering requirements
     * @return exactly the verified original bytes
     * @throws IllegalArgumentException if decoding fails or the expected length or digest does not match
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    byte[] decodeFrames(int originalBytes, String sha256, Iterable<S> frames);
}
