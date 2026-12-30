package org.dnacontainer.sdk;

/**
 * Invertible transform for a single sequence. For community submissions, identical
 * inputs and settings must yield identical output across calls and instances. A fresh
 * codec with the same settings must be able to decode. Concurrent calls may share this instance.
 *
 * @param <S> sequence representation, {@code String} over A, C, G and T for submissions
 */
public interface Reversible<S> {
    /**
     * Apply the transform without changing the input.
     *
     * @param input sequence with the data width allowed by the plugin
     * @return the complete sequence at the declared output width
     * @throws IllegalArgumentException if the input is unsupported
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    S encode(S input);

    /**
     * Invert the transform. Reject detected failures before returning any data.
     * A transform may miss corruption outside its documented detection capability.
     *
     * @param encoded sequence at the declared output width
     * @return the original sequence for a valid encoding
     * @throws IllegalArgumentException if the sequence is malformed or cannot be decoded
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    S decode(S encoded);
}
