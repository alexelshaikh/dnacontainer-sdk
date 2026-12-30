package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.OrderedFrameCodec;
import org.dnacontainer.sdk.Reversible;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

import static org.dnacontainer.sdk.testing.ContractChecks.concurrencyAndCancellation;
import static org.dnacontainer.sdk.testing.ContractChecks.rejects;

/** Mandatory local checks for a trusted Java submission using resolved settings and string frames. */
final class ExportChecks {
    private static final String HASH = digest(new byte[]{27});
    private final List<String> checks = new ArrayList<>();
    private final int width;
    private String parameterCase;

    private ExportChecks(int width) {
        this.width = width;
    }

    static List<String> run(AlgorithmPlugin plugin, int width) {
        var suite = new ExportChecks(width);
        try {
            suite.exercise(plugin);
            return List.copyOf(suite.checks);
        } catch (RuntimeException | AssertionError | LinkageError failure) {
            String name = suite.parameterCase != null ? suite.parameterCase : suite.checks.get(suite.checks.size() - 1);
            throw new IllegalArgumentException("SDK check failed: " + name + ". " +
                    (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()), failure);
        }
    }

    @SuppressWarnings("unchecked")
    private void exercise(AlgorithmPlugin plugin) {
        checks.add("Descriptor, category, target and default settings");
        Descriptor descriptor = plugin.descriptor();
        require(descriptor.equals(plugin.descriptor()), "The descriptor changed between calls.");
        String target = switch (descriptor.category()) {
            case FILE_ENCODER -> "file";
            case CONSTRAINT -> "strand";
            case ERROR_CORRECTION, OPTIMISATION -> "payload";
        };
        require(descriptor.targets().contains(target), "The SDK export requires the target '" + target + "'.");
        Class<?> contract = switch (descriptor.category()) {
            case FILE_ENCODER -> FileEncoderPlugin.class;
            case CONSTRAINT -> DnaConstraintPlugin.class;
            case ERROR_CORRECTION -> ErrorCorrectionPlugin.class;
            case OPTIMISATION -> DnaOptimisationPlugin.class;
        };
        require(compatible(plugin.getClass(), contract, Map.of()),
                "Implement " + contract.getSimpleName() + "<Map<String, String>, String> for this category.");
        var settings = descriptor.resolve(Map.of());
        switch (descriptor.category()) {
            case FILE_ENCODER -> file((FileEncoderPlugin<Map<String, String>, String>) plugin, settings);
            case ERROR_CORRECTION -> {
                var ecc = (ErrorCorrectionPlugin<Map<String, String>, String>) plugin;
                checks.add("ECC capacity for declared targets");
                var inputs = new ArrayList<String>();
                for (String part : descriptor.targets().stream().sorted().toList()) {
                    int capacity = ecc.capacity(part, width, settings);
                    require(capacity > 0 && capacity <= width, "Invalid data capacity.");
                    inputs.addAll(samples(capacity));
                }
                reversible(ecc.codec(width, settings), () -> fresh(ecc).codec(width, settings), inputs);
            }
            case OPTIMISATION -> {
                var transform = (DnaOptimisationPlugin<Map<String, String>, String>) plugin;
                checks.add("Optimisation overhead");
                int overhead = transform.overhead(settings);
                require(overhead >= 0 && overhead < width, "Invalid overhead.");
                reversible(transform.codec(settings), () -> fresh(transform).codec(settings), samples(width - overhead));
            }
            case CONSTRAINT -> constraint((DnaConstraintPlugin<Map<String, String>, String>) plugin, settings);
        }
        if (!descriptor.parameters().isEmpty()) parameterChecks(plugin, descriptor);
        parameterCase = null;
        checks.add("Parallel output and cross-decoding");
        ExportScaling.verify(plugin, width);
    }

    // The full suite above covers defaults. For each other setting, exercise the real algorithm
    // on a small input and use an independent instance without loading classes for each choice.
    @SuppressWarnings("unchecked")
    private void parameterChecks(AlgorithmPlugin plugin, Descriptor descriptor) {
        var independent = fresh(plugin);
        for (var test : ParameterSchema.cases(descriptor.parameters())) {
            parameterCase = "parameter '" + test.name() + "' (" + test.reason() + ")";
            var supplied = Map.of(test.name(), test.value());
            if (!test.valid()) {
                rejects(() -> descriptor.resolve(supplied));
                continue;
            }
            var settings = descriptor.resolve(supplied);
            require(test.value().equals(settings.get(test.name())), "The supplied value did not reach the resolved settings.");
            switch (descriptor.category()) {
                case FILE_ENCODER -> {
                    var file = (FileEncoderPlugin<Map<String, String>, String>) plugin;
                    var other = (FileEncoderPlugin<Map<String, String>, String>) independent;
                    var bytes = new byte[width / 4 + 1];
                    new Random(42).nextBytes(bytes);
                    ContractChecks.sizing(file, settings, width, bytes.length);
                    var encoder = file.open(settings, width, () -> 1);
                    roundTrip(file, settings, width, bytes, encoder instanceof OrderedFrameCodec<?>, encoder,
                            () -> other.open(settings, width, () -> 1));
                }
                case ERROR_CORRECTION -> {
                    var ecc = (ErrorCorrectionPlugin<Map<String, String>, String>) plugin;
                    var other = (ErrorCorrectionPlugin<Map<String, String>, String>) independent;
                    for (String part : descriptor.targets()) {
                        int capacity = ecc.capacity(part, width, settings);
                        require(capacity > 0 && capacity <= width, "Invalid data capacity for " + part + ".");
                        transformCase(ecc.codec(width, settings), other.codec(width, settings), capacity);
                    }
                }
                case OPTIMISATION -> {
                    var transform = (DnaOptimisationPlugin<Map<String, String>, String>) plugin;
                    var other = (DnaOptimisationPlugin<Map<String, String>, String>) independent;
                    int overhead = transform.overhead(settings);
                    require(overhead >= 0 && overhead < width, "Invalid overhead.");
                    transformCase(transform.codec(settings), other.codec(settings), width - overhead);
                }
                case CONSTRAINT -> {
                    var rule = (DnaConstraintPlugin<Map<String, String>, String>) plugin;
                    var other = (DnaConstraintPlugin<Map<String, String>, String>) independent;
                    for (String input : samples(width)) {
                        int mask = rule.violations(settings, input);
                        ContractChecks.flags(rule, settings, input, mask);
                        ContractChecks.flags(other, settings, input, mask);
                    }
                }
            }
        }
    }

    private void transformCase(Reversible<String> codec, Reversible<String> other, int length) {
        for (String input : samples(length)) {
            String output = codec.encode(input);
            bases(output, width);
            require(input.equals(other.decode(output)), "A fresh plugin must recover the original input.");
            require(output.equals(other.encode(input)), "The transform must be deterministic across instances.");
        }
    }

    // Generic types are erased at invocation. Resolve inherited contracts before calling the plugin.
    private static boolean compatible(Type type, Class<?> contract, Map<Type, Type> variables) {
        Class<?> raw;
        if (type instanceof ParameterizedType parent) {
            raw = (Class<?>) parent.getRawType();
            variables = new HashMap<>(variables);
            Type[] arguments = parent.getActualTypeArguments();
            for (int i = 0; i < arguments.length; i++)
                variables.put(raw.getTypeParameters()[i], variables.getOrDefault(arguments[i], arguments[i]));
        } else if (type instanceof Class<?> c) raw = c;
        else return false;
        if (!contract.isAssignableFrom(raw)) return false;
        if (raw == contract) {
            var parameters = raw.getTypeParameters();
            if (variables.get(parameters[1]) != String.class
                    || !(variables.get(parameters[0]) instanceof ParameterizedType map)
                    || map.getRawType() != Map.class) return false;
            for (Type argument : map.getActualTypeArguments())
                if (variables.getOrDefault(argument, argument) != String.class) return false;
            return true;
        }
        for (Type parent : raw.getGenericInterfaces())
            if (compatible(parent, contract, variables)) return true;
        return compatible(raw.getGenericSuperclass(), contract, variables);
    }

    @SuppressWarnings("unchecked")
    private static <P extends AlgorithmPlugin> P fresh(P plugin) {
        var instance = SourceBuild.fresh(plugin);
        require(plugin.descriptor().equals(instance.descriptor()), "The descriptor changed between instances.");
        return (P) instance;
    }

    private void file(FileEncoderPlugin<Map<String, String>, String> plugin, Map<String, String> settings) {
        checks.add("File sizing and checkpoints");
        var codec = plugin.open(settings, width, () -> 1);
        int boundary = width / 4;
        ContractChecks.sizing(plugin, settings, width, 0);
        ContractChecks.sizing(plugin, settings, width, 4096);
        rejects(() -> codec.strandCount(-1));

        boolean ordered = codec instanceof OrderedFrameCodec<?>;
        if (ordered) {
            checks.add("Ordered frames and independent chunks");
            var descriptor = plugin.descriptor();
            require(descriptor.formatVersion() == 1
                            && descriptor.backends().equals(Set.of("classic", "native"))
                            && descriptor.targets().equals(Set.of("file", "text")),
                    "Ordered codecs require format 1, Classic and Native, and file and text targets.");
            require(Arrays.equals(new int[]{4096}, plugin.sizingCheckpoints(settings, 4096)),
                    "Ordered sizing must have one endpoint.");
            orderedChunks(plugin, width, boundary * 2 + 1, boundary);
            orderedWidths(plugin);
        }

        checks.add("Deterministic frames, independent decoding and SHA-256");
        for (byte[] bytes : ContractChecks.vectors(boundary)) roundTrip(plugin, width, bytes, ordered);

        checks.add("Malformed frames, corruption and length validation");
        var frames = List.copyOf(codec.encodeFrames(new byte[]{27}));
        var decoder = open(plugin, width);
        malformed(decoder, frames);

        checks.add("Concurrent file calls and cancellation");
        concurrencyAndCancellation(() -> require(frames.equals(codec.encodeFrames(new byte[]{27})),
                "Concurrent encoding changed the frames."));
        concurrencyAndCancellation(() -> require(Arrays.equals(new byte[]{27}, decoder.decodeFrames(1, HASH, frames)),
                "Concurrent decode returned different bytes."));
    }

    private static FrameCodec<String> open(FileEncoderPlugin<Map<String, String>, String> plugin, int width) {
        var instance = fresh(plugin);
        return instance.open(instance.descriptor().resolve(Map.of()), width, () -> 1);
    }

    private static List<String> roundTrip(FileEncoderPlugin<Map<String, String>, String> plugin,
                                          int width, byte[] bytes, boolean ordered) {
        return roundTrip(plugin, plugin.descriptor().resolve(Map.of()), width, bytes, ordered,
                open(plugin, width), () -> open(plugin, width));
    }

    private static List<String> roundTrip(FileEncoderPlugin<Map<String, String>, String> plugin,
                                          Map<String, String> settings, int width, byte[] bytes, boolean ordered,
                                          FrameCodec<String> encoder, Supplier<FrameCodec<String>> reopen) {
        int size = bytes.length;
        int bound = encoder.strandCount(size);
        var source = bytes.clone();
        var frames = List.copyOf(encoder.encodeFrames(source));
        require(Arrays.equals(source, bytes), "Encoder changed the source bytes.");
        require(frames.size() <= bound, "The strand count exceeds the size estimate.");
        for (String frame : frames) bases(frame, width);
        var decoder = reopen.get();
        String hash = digest(bytes);
        require(Arrays.equals(bytes, decoder.decodeFrames(size, hash, frames)),
                "A fresh plugin must recover the original bytes.");
        var verifier = reopen.get();
        String wrong = (hash.startsWith("0") ? "1" : "0") + hash.substring(1);
        rejects(() -> verifier.decodeFrames(size, wrong, frames));
        require(frames.equals(encoder.encodeFrames(bytes.clone()))
                        && frames.equals(reopen.get().encodeFrames(bytes.clone())),
                "File encoding must be deterministic across calls and instances.");
        if (ordered) {
            int count = (size + width / 4 - 1) / (width / 4);
            require(encoder instanceof OrderedFrameCodec<?> && decoder instanceof OrderedFrameCodec<?>
                            && frames.size() == count && bound == count && decoder.strandCount(size) == count,
                    "Ordered frames must use the exact fixed rate at width " + width + ".");
            require(Arrays.equals(plugin.sizingCheckpoints(settings, size), new int[]{size}),
                    "Ordered sizing must return just the requested size.");
            require(reopen.get() instanceof OrderedFrameCodec<String> chunk
                    && Arrays.equals(bytes, chunk.decodeChunk(size, frames)), "Incorrect chunk.");
        }
        return frames;
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void malformed(FrameCodec<String> codec, List<String> frames) {
        rejects(() -> codec.decodeFrames(1, HASH, List.of()));
        rejects(() -> codec.decodeFrames(2, HASH, frames));
        String first = frames.get(0);
        var damaged = new ArrayList<>(frames);
        damaged.set(0, first.substring(1));
        rejects(() -> codec.decodeFrames(1, HASH, damaged));
        damaged.set(0, "X" + first.substring(1));
        rejects(() -> codec.decodeFrames(1, HASH, damaged));
        damaged.set(0, substitute(first));
        try {
            byte[] decoded = codec.decodeFrames(1, HASH, damaged);
            require(Arrays.equals(new byte[]{27}, decoded), "Damaged frames yielded incorrect data.");
        } catch (IllegalArgumentException rejected) {
            // A file codec may either recover the original bytes or reject the damaged object.
        }
    }

    // Keep these fixtures in sync with the independent workspace checks.
    private void orderedWidths(FileEncoderPlugin<Map<String, String>, String> plugin) {
        checks.add("Frame widths 4, 116 and 128 bases");
        roundTrip(plugin, 4, new byte[0], true);
        roundTrip(plugin, 4, new byte[]{(byte) 255}, true);
        roundTrip(plugin, 116, new byte[30], true);
        orderedChunks(plugin, 128, 257, 128);

        checks.add("512 KiB in 65,536 frames of 32 bases");
        byte[] maximum = new byte[512 * 1024];
        new Random(43).nextBytes(maximum);
        roundTrip(plugin, 32, maximum, true);
    }

    private static OrderedFrameCodec<String> ordered(FileEncoderPlugin<Map<String, String>, String> plugin, int width) {
        if (open(plugin, width) instanceof OrderedFrameCodec<String> codec) return codec;
        throw new AssertionError("Expected an ordered frame codec at width " + width + ".");
    }

    private static void orderedChunks(FileEncoderPlugin<Map<String, String>, String> plugin,
                                      int width, int length, int offset) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        var frames = roundTrip(plugin, width, bytes, true);
        int boundary = width / 4;
        var tail = frames.subList(offset / boundary, frames.size());
        byte[] expected = Arrays.copyOfRange(bytes, offset, bytes.length);
        require(Arrays.equals(plugin.sizingCheckpoints(plugin.descriptor().resolve(Map.of()), expected.length),
                        new int[]{expected.length}),
                "Ordered chunk sizing must return just the requested size.");
        var encoder = ordered(plugin, width);
        var codec = ordered(plugin, width);
        require(encoder.strandCount(expected.length) == tail.size() && codec.strandCount(expected.length) == tail.size(),
                "Incorrect ordered chunk count.");
        require(tail.equals(encoder.encodeFrames(expected.clone())), "Encoding depends on chunk position.");
        require(Arrays.equals(expected, codec.decodeChunk(expected.length, tail)), "Incorrect final chunk.");
        var verifier = ordered(plugin, width);
        rejects(() -> verifier.decodeFrames(length, "0".repeat(64), frames));
        rejects(() -> codec.decodeChunk(bytes.length, tail));
        rejects(() -> codec.decodeChunk(expected.length, frames));
        rejects(() -> codec.decodeChunk(boundary, List.of(frames.get(0).substring(1))));
        rejects(() -> codec.decodeChunk(boundary, List.of("X" + frames.get(0).substring(1))));
    }

    private void reversible(Reversible<String> codec, Supplier<Reversible<String>> open, List<String> inputs) {
        checks.add("Deterministic ACGT frames and independent decoding");
        var encoded = inputs.stream().map(codec::encode).toList();
        var repeat = open.get();
        for (int i = inputs.size() - 1; i >= 0; i--) {
            bases(encoded.get(i), width);
            String input = inputs.get(i);
            var decoder = open.get();
            require(input.equals(decoder.decode(encoded.get(i))), "A fresh plugin must recover the original input.");
            require(encoded.get(i).equals(codec.encode(input)) && encoded.get(i).equals(repeat.encode(input)),
                    "The transform must be deterministic across calls and instances.");
        }
        checks.add("Transform output format after a substitution");
        var decoder = open.get();
        try {
            bases(decoder.decode(substitute(encoded.get(0))), inputs.get(0).length());
        } catch (IllegalArgumentException rejected) {
            // Correction strength is specific to the algorithm and its settings.
        }
        checks.add("Concurrent transform calls and cancellation");
        concurrencyAndCancellation(() -> require(encoded.get(0).equals(codec.encode(inputs.get(0))),
                "Concurrent encoding changed the result."));
        concurrencyAndCancellation(() -> require(inputs.get(0).equals(decoder.decode(encoded.get(0))),
                "Concurrent decode lost data."));
    }

    private void constraint(DnaConstraintPlugin<Map<String, String>, String> plugin, Map<String, String> settings) {
        checks.add("Repeatable constraint masks on varied inputs");
        var inputs = samples(width);
        var masks = inputs.stream().map(input -> plugin.violations(settings, input)).toList();
        var independent = fresh(plugin);
        for (int i = inputs.size() - 1; i >= 0; i--) {
            ContractChecks.flags(plugin, settings, inputs.get(i), masks.get(i));
            ContractChecks.flags(independent, settings, inputs.get(i), masks.get(i));
        }
        checks.add("Concurrent evaluation and cancellation");
        concurrencyAndCancellation(() -> ContractChecks.flags(plugin, settings, inputs.get(0), masks.get(0)));
    }

    private static List<String> samples(int length) {
        return List.of("ACGT".repeat((length + 3) / 4).substring(0, length),
                "A".repeat(length), "C".repeat(length), "G".repeat(length), "T".repeat(length));
    }

    private static String substitute(String frame) {
        return (frame.startsWith("A") ? "C" : "A") + frame.substring(1);
    }

    private static void bases(String value, int expectedWidth) {
        require(value.length() == expectedWidth, "Incorrect width.");
        require(value.chars().allMatch(c -> "ACGT".indexOf(c) >= 0), "Invalid frame alphabet.");
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }
}
