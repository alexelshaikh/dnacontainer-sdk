package org.dnacontainer.sdk.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.Reversible;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Three copies of each character. Corrects one substitution per triple. */
public final class TripleCopy implements ErrorCorrectionPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.triple-copy", "Triple copy",
            Category.ERROR_CORRECTION, 1, "1.0.0", Set.of("classic", "native"), Set.of("payload"), List.of(), false);

    @Override public Descriptor descriptor() { return DESCRIPTION; }

    @Override public int capacity(String part, int bases, Map<String, String> settings) {
        DESCRIPTION.resolve(settings);
        if (!"payload".equalsIgnoreCase(part) || bases < 3 || bases % 3 != 0)
            throw new IllegalArgumentException("Choose a payload width divisible by three.");
        return bases / 3;
    }

    @Override public Reversible<String> codec(int bases, Map<String, String> settings) {
        int length = capacity("payload", bases, settings);
        return new Reversible<>() {
            @Override public String encode(String input) {
                if (input.length() != length) throw new IllegalArgumentException("Invalid input width.");
                var result = new StringBuilder(bases);
                for (int i = 0; i < length; i++) {
                    AlgorithmPlugin.checkCancelled();
                    char c = input.charAt(i);
                    result.append(c).append(c).append(c);
                }
                return result.toString();
            }

            @Override public String decode(String encoded) {
                if (encoded.length() != bases) throw new IllegalArgumentException("Invalid protected width.");
                var result = new StringBuilder(length);
                for (int i = 0; i < bases; i += 3) {
                    AlgorithmPlugin.checkCancelled();
                    char a = encoded.charAt(i), b = encoded.charAt(i + 1), c = encoded.charAt(i + 2);
                    if (a == b || a == c) result.append(a);
                    else if (b == c) result.append(b);
                    else throw new IllegalArgumentException("No majority.");
                }
                return result.toString();
            }
        };
    }
}
