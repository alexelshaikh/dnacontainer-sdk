package org.dnacontainer.sdk.testing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.StringJoiner;
import java.util.TreeMap;

/** Reproducible, synthetic inputs. Changing a generator or its parameters requires a new profile ID. */
public final class BenchmarkProfile {
    /** Versioned workload identifier. */
    public static final String ID = "sdk-synthetic-v2";
    /** Seed passed to {@link Random} for the random byte stream. */
    public static final long SEED = 42L;
    /** Parallelism hint supplied to file encoders. */
    public static final int PARALLELISM = 1;

    /** Expected name, input length and lowercase SHA-256 of one synthetic workload. */
    public record Sample(String label, int bytes, String sha256) {}

    private static final List<Sample> SAMPLES = inputs().stream()
            .map(input -> new Sample(input.label, input.bytes.length, sha256(input.bytes))).toList();

    private BenchmarkProfile() {}

    /** @return immutable workload metadata in export order, without executing any plugin */
    public static List<Sample> samples() {
        return SAMPLES;
    }

    /**
     * Rebuild the UTF-8 digest of the compact matrix configuration without running the plugin.
     * @param formatVersion positive storage format version from the descriptor
     * @param width frame width in bases
     * @param parameters resolved settings as text, sorted by parameter name before hashing
     * @return the lowercase hexadecimal SHA-256 of the configuration
     */
    public static String configSha256(int formatVersion, int width, Map<String, String> parameters) {
        return sha256(configJson(formatVersion, width, parameters).getBytes(StandardCharsets.UTF_8));
    }

    static String configJson(int formatVersion, int width, Map<String, String> parameters) {
        var values = new StringJoiner(",", "{", "}");
        new TreeMap<>(parameters).forEach((key, value) -> values.add(quote(key) + ":" + quote(value)));
        return "{\"formatVersion\":" + formatVersion + ",\"width\":" + width
                + ",\"parallelism\":" + PARALLELISM + ",\"parameters\":" + values + "}";
    }

    private static String quote(String text) {
        if (text.codePoints().anyMatch(c -> Character.getType(c) == Character.SURROGATE
                || c == 0x2028 || c == 0x2029 || Character.isISOControl(c) && c != '\n' && c != '\t' && c != '\r'))
            throw new IllegalArgumentException("Invalid control or Unicode character in benchmark settings.");
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    record Input(String label, byte[] bytes) {}

    static List<Input> inputs() {
        var all = new byte[16384];
        for (int i = 0; i < all.length; i++) all[i] = (byte) i;
        var random = new byte[16384];
        new Random(SEED).nextBytes(random);
        var alternating = new byte[4096];
        var sparse = new byte[4096];
        for (int i = 0; i < alternating.length; i++) {
            alternating[i] = (byte) (i % 2 == 0 ? 0x55 : 0xaa);
            if (i % 16 == 0) sparse[i] = (byte) (i / 16);
        }
        var text = "DNAContainer \u03bc\n".repeat(256).getBytes(StandardCharsets.UTF_8);
        // Keep the original three rows in order. Smaller workloads use exact prefixes of the larger ones.
        return List.of(new Input("All byte values", Arrays.copyOf(all, 4096)),
                new Input("Zeros", new byte[4096]),
                new Input("Seeded random", random),
                new Input("All byte values small", Arrays.copyOf(all, 256)),
                new Input("All byte values large", all),
                new Input("Zeros small", new byte[256]),
                new Input("Zeros large", new byte[16384]),
                new Input("Seeded random small", Arrays.copyOf(random, 256)),
                new Input("Seeded random medium", Arrays.copyOf(random, 4096)),
                new Input("Alternating bits", alternating),
                new Input("Sparse bytes", sparse),
                new Input("UTF-8 text", text));
    }

    static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
