package org.dnacontainer.sdk.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.Reversible;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** A reversible transform with zero overhead. Leaves an unpaired final character intact. */
public final class SwapPairs implements DnaOptimisationPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.swap-pairs", "Swap adjacent pairs",
            Category.OPTIMISATION, 1, "1.0.0", Set.of("classic", "native"), Set.of("payload"), List.of(), false);

    @Override public Descriptor descriptor() { return DESCRIPTION; }

    @Override public int overhead(Map<String, String> settings) {
        DESCRIPTION.resolve(settings);
        return 0;
    }

    @Override public Reversible<String> codec(Map<String, String> settings) {
        DESCRIPTION.resolve(settings);
        return new Reversible<>() {
            @Override public String encode(String input) {
                AlgorithmPlugin.checkCancelled();
                char[] data = input.toCharArray();
                for (int i = 1; i < data.length; i += 2) {
                    char first = data[i - 1];
                    data[i - 1] = data[i];
                    data[i] = first;
                }
                return new String(data);
            }

            @Override public String decode(String encoded) { return encode(encoded); }
        };
    }
}
