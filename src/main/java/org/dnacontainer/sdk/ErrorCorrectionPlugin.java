package org.dnacontainer.sdk;

/**
 * Error correction for one part of a strand. Declare {@code payload} and optionally
 * {@code address} for Classic. Document the errors the codec can correct and detect.
 *
 * @param <C> resolved settings, {@code Map<String, String>} for submissions
 * @param <S> sequence representation, {@code String} for submissions
 */
public interface ErrorCorrectionPlugin<C, S> extends AlgorithmPlugin {
    /**
     * Compute how many data bases fit in the protected output. For example, a codec that
     * triples every input base can fit 64 data bases in a protected width of 192.
     *
     * @param part declared target, {@code payload} or {@code address}
     * @param bases total protected width including redundancy
     * @param settings resolved plugin settings
     * @return the exact unprotected input width, between 1 and {@code bases} inclusive
     * @throws IllegalArgumentException if the part, width or settings are unsupported
     */
    int capacity(String part, int bases, C settings);

    /**
     * Create a transform for the protected width. It must handle the input capacity
     * reported for each declared target and decode independently of the encoding instance.
     *
     * @param bases total protected width including redundancy
     * @param settings resolved plugin settings
     * @return a transform that encodes to exactly {@code bases} positions
     * @throws IllegalArgumentException if the width or settings are unsupported
     */
    Reversible<S> codec(int bases, C settings);
}
