package org.dnacontainer.sdk;

import java.util.concurrent.CancellationException;

/** Common entry point for one release. See the <a href="package-summary.html">plugin contracts</a>. */
public interface AlgorithmPlugin {
    /** SDK release used to build the plugin. */
    String SDK_VERSION = "0.5.0";
    /** {@return stable metadata for this implementation across calls and instances} */
    Descriptor descriptor();

    /** Poll at entry and in long loops. Throws {@link CancellationException} without clearing the interrupt. */
    static void checkCancelled() {
        if (Thread.currentThread().isInterrupted())
            throw new CancellationException("Algorithm execution cancelled.");
    }
}
