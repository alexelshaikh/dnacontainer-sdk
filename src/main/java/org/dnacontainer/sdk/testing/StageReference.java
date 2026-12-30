package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Reversible;

/** Fixed baselines for the individual stages of the SDK benchmark. */
final class StageReference {
    private StageReference() {}

    static Reversible<String> triple(int width) {
        if (width < 3) throw new IllegalArgumentException("A triple requires at least three bases.");
        int capacity = width / 3;
        String padding = "A".repeat(width % 3);
        return new Reversible<>() {
            @Override public String encode(String input) {
                AlgorithmPlugin.checkCancelled();
                if (input == null || input.length() != capacity) throw new IllegalArgumentException("Invalid input width.");
                var result = new StringBuilder(width);
                for (int i = 0; i < capacity; i++) {
                    char c = base(input, i);
                    result.append(c).append(c).append(c);
                }
                return result.append(padding).toString();
            }

            @Override public String decode(String encoded) {
                AlgorithmPlugin.checkCancelled();
                if (encoded == null || encoded.length() != width || !encoded.endsWith(padding))
                    throw new IllegalArgumentException("Invalid frame width or padding.");
                var result = new StringBuilder(capacity);
                for (int i = 0; i < capacity * 3; i += 3) {
                    char a = base(encoded, i), b = base(encoded, i + 1), c = base(encoded, i + 2);
                    if (a == b || a == c) result.append(a);
                    else if (b == c) result.append(b);
                    else throw new IllegalArgumentException("No majority in triple.");
                }
                return result.toString();
            }
        };
    }

    static Reversible<String> pairSwap() {
        return new Reversible<>() {
            @Override public String encode(String input) {
                AlgorithmPlugin.checkCancelled();
                if (input == null) throw new IllegalArgumentException("Missing sequence.");
                char[] result = new char[input.length()];
                for (int i = 0; i < result.length; i++) {
                    int partner = i ^ 1;
                    result[partner < result.length ? partner : i] = base(input, i);
                }
                return new String(result);
            }

            @Override public String decode(String encoded) { return encode(encoded); }
        };
    }

    static int gc(String frame) {
        AlgorithmPlugin.checkCancelled();
        if (frame == null || frame.isEmpty()) throw new IllegalArgumentException("Expected a non-empty frame.");
        int gc = 0;
        for (int i = 0; i < frame.length(); i++) {
            char base = base(frame, i);
            if (base == 'G' || base == 'C') gc++;
        }
        return 5L * gc < 2L * frame.length() || 5L * gc > 3L * frame.length() ? 1 : 0;
    }

    private static char base(String frame, int position) {
        if ((position & 255) == 0) AlgorithmPlugin.checkCancelled();
        char c = frame.charAt(position);
        if ("ACGT".indexOf(c) < 0) throw new IllegalArgumentException("Invalid base.");
        return c;
    }
}
