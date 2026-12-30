package org.dnacontainer.sdk;

/**
 * Read-only evaluator for the {@code strand} target. Document the meaning of each flag.
 *
 * @param <C> resolved settings, {@code Map<String, String>} for submissions
 * @param <S> strand representation, {@code String} for submissions
 */
public interface DnaConstraintPlugin<C, S> extends AlgorithmPlugin {
    /**
     * Evaluate the strand without changing it. The same settings and strand must produce
     * the same mask even when calls overlap or arrive in a different order.
     *
     * @param settings resolved plugin settings
     * @param strand complete sequence to evaluate
     * @return the bitwise OR of all violation flags, or zero when every check passes
     * @throws IllegalArgumentException if the settings or input are unsupported
     * @throws java.util.concurrent.CancellationException if the calling thread is interrupted
     */
    int violations(C settings, S strand);
}
