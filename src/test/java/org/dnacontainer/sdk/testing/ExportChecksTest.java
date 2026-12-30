package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.DnaOptimisationPlugin;
import org.dnacontainer.sdk.ErrorCorrectionPlugin;
import org.dnacontainer.sdk.FileEncoderPlugin;
import org.dnacontainer.sdk.FrameCodec;
import org.dnacontainer.sdk.OrderedFrameCodec;
import org.dnacontainer.sdk.Parameter;
import org.dnacontainer.sdk.Reversible;
import org.dnacontainer.sdk.example.ByteFrames;
import org.dnacontainer.sdk.example.LengthLimit;
import org.dnacontainer.sdk.example.SwapPairs;
import org.dnacontainer.sdk.example.TripleCopy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.*;

class ExportChecksTest {
    @Test
    void allExampleReportsUseCompactCheckNames() {
        for (AlgorithmPlugin plugin : List.of(new ByteFrames(), new TripleCopy(), new SwapPairs(), new LengthLimit())) {
            var passed = ExportChecks.run(plugin, 192);
            assertTrue(passed.size() >= 4 && passed.size() <= 9);
            assertEquals("Parallel output and cross-decoding", passed.get(passed.size() - 1));
            assertTrue(passed.stream().allMatch(name -> name.matches("[^|\\r\\n]{1,60}")));
            assertTrue(passed.stream().anyMatch(name -> name.contains("cancellation")));
        }
        assertTrue(ExportChecks.run(new ByteFrames(), 8).stream().anyMatch(name -> name.contains("Ordered")));
    }

    @Test
    void usesTheDeclaredCategoryAndSelectedWidth() {
        fails(new ByteFrames()::descriptor, "category");
        var failure = assertThrows(IllegalArgumentException.class, () -> ExportChecks.run(new TripleCopy(), 8));
        assertTrue(failure.getMessage().contains("capacity"));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }

    @Test
    void aGeneralFileCodecCanUseAnUpperBoundButMustVerifyIntegrity() {
        assertFalse(ExportChecks.run(new FilePlugin(), 192).stream()
                .anyMatch(name -> name.contains("Ordered")));
        fails(new MissingHashCheck(), "SHA-256");
        fails(new InvalidSizing(), "sizing");
        fails(new MissingFrameCheck(), "Malformed");
    }

    @Test
    void orderedChunksAreCheckedSeparatelyFromCompleteFiles() {
        fails(new InvalidChunks(), "Ordered");
        fails(new MinimumEight(), "widths 4");
        fails(new SmallBatchOnly(), "512 KiB");
        fails(new MissingText(), "file and text");
    }

    @Test
    void freshDecodersCannotDependOnStateSeededDuringEncoding() {
        fails(new SeededEncoder(), "unseeded");
        fails(new SeededTransform(), "unseeded");
        fails(new ChangingTransform(), "deterministic");
    }

    @Test
    void compiledSourceCannotPassDataToTheDecoderThroughStaticFields() {
        String program = """
                package example;
                import java.util.*;
                import org.dnacontainer.sdk.*;
                public class StaticSeed implements DnaOptimisationPlugin<Map<String,String>,String> {
                    private static boolean seeded;
                    public Descriptor descriptor() {
                        return new Descriptor("org.example.seed", "Seed", Category.OPTIMISATION, 1, "1.0.0",
                                Set.of("classic"), Set.of("payload"), List.of(), false);
                    }
                    public int overhead(Map<String,String> settings) { return 0; }
                    public Reversible<String> codec(Map<String,String> settings) {
                        return new Reversible<>() {
                            public String encode(String input) {
                                AlgorithmPlugin.checkCancelled();
                                seeded = true;
                                return input;
                            }
                            public String decode(String encoded) {
                                AlgorithmPlugin.checkCancelled();
                                if (!seeded) throw new IllegalStateException("missing static state");
                                return encoded;
                            }
                        };
                    }
                }
                """;
        var failure = assertThrows(IllegalArgumentException.class, () -> SourceBuild.run("StaticSeed.java", program,
                plugin -> ExportChecks.run(plugin, 192)));
        assertTrue(failure.getMessage().contains("missing static state"), failure.getMessage());
    }

    @Test
    void aCancellableDecoderCannotMaskAnEncoderIgnoringInterrupts() {
        fails(new IgnoredInterrupt(), "cancellation");
    }

    @Test
    void theEccContractSpecifiesNoUniversalCorrectionStrength() {
        ExportChecks.run(new NoCorrection(), 192);
    }

    @Test
    void invalidCapacityAndNonDnaOutputBlockReversiblePlugins() {
        fails(new ErrorCorrectionPlugin<Map<String, String>, String>() {
            public Descriptor descriptor() { return new TripleCopy().descriptor(); }
            public int capacity(String part, int width, Map<String, String> settings) { return width + 1; }
            public Reversible<String> codec(int width, Map<String, String> settings) { throw new AssertionError(); }
        }, "capacity");
        fails(new DnaOptimisationPlugin<Map<String, String>, String>() {
            public Descriptor descriptor() { return new SwapPairs().descriptor(); }
            public int overhead(Map<String, String> settings) { return 1; }
            public Reversible<String> codec(Map<String, String> settings) {
                return new Reversible<>() {
                    public String encode(String input) { return "X" + input; }
                    public String decode(String encoded) { return encoded.substring(1); }
                };
            }
        }, "ACGT");
    }

    @Test
    void constraintMasksArePluginDefinedButMustBeRepeatableAndCancellable() {
        ExportChecks.run(new Rule(), 192);
        fails(new StatefulRule(), "constraint masks");
        fails(new UninterruptibleRule(), "cancellation");
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void exportRequiresTheRightTargetAndGenericContract() {
        fails(new Rule() {
            @Override public Descriptor descriptor() { return target(super.descriptor(), "strnad"); }
        }, "target 'strand'");
        fails(new FilePlugin() {
            @Override public Descriptor descriptor() { return target(super.descriptor(), "text"); }
        }, "target 'file'");
        fails(new NoCorrection() {
            @Override public Descriptor descriptor() { return target(super.descriptor(), "address"); }
        }, "target 'payload'");
        fails(new SeededTransform() {
            @Override public Descriptor descriptor() { return target(super.descriptor(), "address"); }
        }, "target 'payload'");
        fails(new DnaConstraintPlugin<Map<String, Integer>, String>() {
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, Integer> settings, String strand) { return 0; }
        }, "DnaConstraintPlugin<Map<String, String>, String>");
        fails(new DnaConstraintPlugin<Map<String, String>, byte[]>() {
            public Descriptor descriptor() { return new LengthLimit().descriptor(); }
            public int violations(Map<String, String> settings, byte[] strand) { return 0; }
        }, "DnaConstraintPlugin<Map<String, String>, String>");
    }

    private static Descriptor target(Descriptor d, String target) {
        return new Descriptor(d.id(), d.label(), d.category(), d.formatVersion(), d.implementationVersion(),
                d.backends(), Set.of(target), d.parameters(), d.legacy());
    }

    private static void fails(AlgorithmPlugin plugin, String check) {
        var failure = assertThrows(IllegalArgumentException.class, () -> ExportChecks.run(plugin, 192));
        assertTrue(failure.getMessage().contains(check), failure.getMessage());
        assertNotNull(failure.getCause());
    }

    @Test
    void exercisesVariantsOnAllFourContractsAndReportsTheSettingThatFailed() {
        fails(new ParameterFile(), "parameter 'enabled' (true)");
        fails(new ParameterCorrection(), "parameter 'amount' (minimum 1)");
        fails(new ParameterRule(), "parameter 'limit' (maximum 16384)");
        var failure = assertThrows(IllegalArgumentException.class, () -> ExportChecks.run(new ParameterTransform(), 192));
        assertTrue(failure.getMessage().contains("parameter 'mode' (choice 3)"));
        String cli = ExportDiagnostics.message(failure, null);
        assertTrue(cli.contains("parameter check failed") && cli.contains("defaults"));
        assertFalse(cli.contains("mode") || cli.contains("choice 3"));
    }

    private static Descriptor with(Descriptor d, Parameter parameter) {
        return new Descriptor(d.id(), d.label(), d.category(), d.formatVersion(), d.implementationVersion(),
                d.backends(), d.targets(), List.of(parameter), d.legacy());
    }

    public static class ParameterFile extends FilePlugin {
        @Override public Descriptor descriptor() {
            return with(super.descriptor(), new Parameter("enabled", "Enabled", "boolean", "false", null, null));
        }
        @Override public int[] sizingCheckpoints(Map<String, String> settings, int limit) {
            assertTrue(settings.containsKey("enabled"));
            return new int[]{limit};
        }
        @Override public FrameCodec<String> open(Map<String, String> settings, int width, IntSupplier parallelism) {
            if (settings.get("enabled").equals("true")) throw new IllegalStateException("Unsupported setting.");
            return new ByteFrames().open(Map.of(), width, parallelism);
        }
    }

    public static class ParameterCorrection extends NoCorrection {
        @Override public Descriptor descriptor() {
            return with(super.descriptor(), new Parameter("amount", "Amount", "integer", "4", 1L, null));
        }
        @Override public int capacity(String part, int width, Map<String, String> settings) {
            return settings.get("amount").equals("1") ? 0 : width;
        }
        @Override public Reversible<String> codec(int width, Map<String, String> settings) {
            return new SwapPairs().codec(Map.of());
        }
    }

    public static class ParameterRule extends Rule {
        @Override public int violations(Map<String, String> settings, String strand) {
            if (settings.get("limit").equals("16384")) throw new IllegalStateException("Unsupported limit.");
            return super.violations(settings, strand);
        }
    }

    public static class ParameterTransform implements DnaOptimisationPlugin<Map<String, String>, String> {
        public Descriptor descriptor() {
            return with(new SwapPairs().descriptor(), new Parameter("mode", "Mode", "string", "A", null, null,
                    "", "", List.of("A", "B", "C")));
        }
        public int overhead(Map<String, String> settings) { return 0; }
        public Reversible<String> codec(Map<String, String> settings) {
            if (settings.get("mode").equals("C")) return new Reversible<>() {
                public String encode(String input) { return input; }
                public String decode(String encoded) { return ""; }
            };
            return new SwapPairs().codec(Map.of());
        }
    }

    public abstract static class GenericRule<T> implements DnaConstraintPlugin<Map<String, T>, T> {
        public Descriptor descriptor() { return new LengthLimit().descriptor(); }
    }

    public static class Rule extends GenericRule<String> {
        public int violations(Map<String, String> settings, String strand) {
            AlgorithmPlugin.checkCancelled();
            assertEquals(Set.of("limit"), settings.keySet());
            assertTrue(Set.of("1", "8", "16384").contains(settings.get("limit")));
            return Integer.MIN_VALUE;
        }
    }

    public static class StatefulRule extends Rule {
        private int count;
        @Override public int violations(Map<String, String> settings, String strand) { return ++count; }
    }

    public static class UninterruptibleRule extends Rule {
        @Override public int violations(Map<String, String> settings, String strand) { return 0; }
    }

    public static class NoCorrection implements ErrorCorrectionPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new TripleCopy().descriptor(); }
        public int capacity(String part, int width, Map<String, String> settings) { return width; }
        public Reversible<String> codec(int width, Map<String, String> settings) {
            return new SwapPairs().codec(settings);
        }
    }

    public static class SeededTransform implements DnaOptimisationPlugin<Map<String, String>, String> {
        private boolean seeded;
        public Descriptor descriptor() { return new SwapPairs().descriptor(); }
        public int overhead(Map<String, String> settings) { return 0; }
        public Reversible<String> codec(Map<String, String> settings) {
            return new Reversible<>() {
                public String encode(String input) { seeded = true; return input; }
                public String decode(String encoded) {
                    if (!seeded) throw new IllegalStateException("unseeded");
                    return encoded;
                }
            };
        }
    }

    public static class ChangingTransform extends SeededTransform {
        @Override public int overhead(Map<String, String> settings) { return 1; }
        @Override public Reversible<String> codec(Map<String, String> settings) {
            return new Reversible<>() {
                private int count;
                public String encode(String input) { return (count++ % 2 == 0 ? "A" : "C") + input; }
                public String decode(String encoded) { return encoded.substring(1); }
            };
        }
    }

    public static class FilePlugin implements FileEncoderPlugin<Map<String, String>, String> {
        public Descriptor descriptor() { return new ByteFrames().descriptor(); }
        public int[] sizingCheckpoints(Map<String, String> settings, int limit) { return new int[]{limit}; }
        public FrameCodec<String> open(Map<String, String> settings, int width, IntSupplier parallelism) {
            return codec(width);
        }
        FrameCodec<String> codec(int width) { return new Frames(); }
    }

    public static class SeededEncoder extends FilePlugin {
        private boolean seeded;
        @Override FrameCodec<String> codec(int width) {
            return new Frames() {
                @Override public List<String> encodeFrames(byte[] bytes) {
                    seeded = true;
                    return super.encodeFrames(bytes);
                }
                @Override public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
                    if (!seeded) throw new IllegalStateException("unseeded");
                    return super.decodeFrames(size, hash, frames);
                }
            };
        }
    }

    public static class MissingHashCheck extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            return new Frames() {
                @Override public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
                    return delegate.decodeChunk(size, frames);
                }
            };
        }
    }

    public static class InvalidSizing extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            return new Frames() {
                @Override public int strandCount(int size) { return size == 23 ? 0 : super.strandCount(size); }
            };
        }
    }

    public static class MissingFrameCheck extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            return new Frames() {
                @Override public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
                    if (size > 0 && !frames.iterator().hasNext()) return new byte[0];
                    return super.decodeFrames(size, hash, frames);
                }
            };
        }
    }

    public static class IgnoredInterrupt extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            return new Frames() {
                @Override public List<String> encodeFrames(byte[] bytes) {
                    if (Thread.currentThread().isInterrupted()) return List.of("A".repeat(width));
                    return super.encodeFrames(bytes);
                }
            };
        }
    }

    public static class InvalidChunks extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            class Invalid extends Frames implements OrderedFrameCodec<String> {
                @Override public int strandCount(int size) { return delegate.strandCount(size); }
                @Override public byte[] decodeChunk(int size, Iterable<String> frames) {
                    return size == 97 ? new byte[0] : delegate.decodeChunk(size, frames);
                }
            }
            return new Invalid();
        }
    }

    public static class MinimumEight extends FilePlugin {
        @Override FrameCodec<String> codec(int width) {
            if (width < 8) throw new IllegalArgumentException("Need at least eight bases.");
            return new ByteFrames().open(Map.of(), width, () -> 1);
        }
    }

    public static class SmallBatchOnly extends FilePlugin {
        @Override FrameCodec<String> codec(int width) { return new ByteFrames().open(Map.of(), width, () -> 1); }
        @Override public int[] sizingCheckpoints(Map<String, String> settings, int limit) {
            if (limit == 512 * 1024) throw new IllegalArgumentException("Batch too large.");
            return super.sizingCheckpoints(settings, limit);
        }
    }

    public static class MissingText extends MinimumEight {
        @Override public Descriptor descriptor() { return target(super.descriptor(), "file"); }
    }

    private static class Frames implements FrameCodec<String> {
        final OrderedFrameCodec<String> delegate = new ByteFrames().open(Map.of(), 192, () -> 1);
        public int strandCount(int size) { return 1 + delegate.strandCount(size); }
        public List<String> encodeFrames(byte[] bytes) { return delegate.encodeFrames(bytes); }
        public byte[] decodeFrames(int size, String hash, Iterable<String> frames) {
            return delegate.decodeFrames(size, hash, frames);
        }
    }
}
