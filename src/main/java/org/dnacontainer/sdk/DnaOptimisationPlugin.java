package org.dnacontainer.sdk;

/**
 * Reversible transform for the {@code payload} target and optionally a Classic {@code address}.
 * The host reserves the declared overhead before giving the input to the transform.
 *
 * @param <C> resolved settings, {@code Map<String, String>} for submissions
 * @param <S> sequence representation, {@code String} for submissions
 */
public interface DnaOptimisationPlugin<C, S> extends AlgorithmPlugin {
    /**
     * Report the exact increase in sequence length. At output width {@code w}, the transform
     * receives {@code w - overhead(settings)} input bases.
     *
     * @param settings resolved plugin settings
     * @return the number of extra bases, from zero to one less than the output width
     * @throws IllegalArgumentException if the settings are unsupported
     */
    int overhead(C settings);

    /**
     * Create a transform that can invert data encoded by a separate instance with the same settings.
     *
     * @param settings resolved plugin settings
     * @return a transform that adds the declared overhead on encode and removes it on decode
     * @throws IllegalArgumentException if the settings are unsupported
     */
    Reversible<S> codec(C settings);
}
