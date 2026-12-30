package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;

import java.time.Instant;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.dnacontainer.sdk.testing.SubmissionExport.quote;

/** One local run. Keep the matrix inside the private report so existing draft and review APIs preserve it. */
record ExportReport(Descriptor descriptor, String file, int width, String hash, List<String> checks,
                    List<ExportBenchmark.Row> rows, List<ExportScaling.Level> scaling, BenchmarkEnvironment environment,
                    SubmissionProject project, int classes, long compileMs, String createdAt) {
    private static final String DIRECT = "Direct two-bit (SDK)";

    ExportReport(Descriptor descriptor, String file, int width, String hash, List<String> checks,
                 List<ExportBenchmark.Row> rows, List<ExportScaling.Level> scaling, BenchmarkEnvironment environment,
                 SubmissionProject project, int classes, long compileMs) {
        this(descriptor, file, width, hash, checks, rows, scaling, environment, project, classes, compileMs,
                new DateTimeFormatterBuilder().appendInstant(3).toFormatter(Locale.ROOT).format(Instant.now()));
    }

    private String reference() {
        return switch (descriptor.category()) {
            case FILE_ENCODER -> "RotatingTre (SDK, portable v1)";
            case ERROR_CORRECTION -> "Triple repetition (SDK)";
            case OPTIMISATION -> "Pair swap (SDK)";
            case CONSTRAINT -> "GC 40-60% (SDK)";
        };
    }

    String category() {
        return switch (descriptor.category()) {
            case FILE_ENCODER -> "ENCODER";
            case ERROR_CORRECTION -> "ECC";
            default -> descriptor.category().name();
        };
    }

    TreeMap<String, String> defaults() {
        var fields = new TreeMap<String, String>();
        String operation = switch (descriptor.category()) {
            case FILE_ENCODER -> "File encoder";
            case ERROR_CORRECTION -> "Error correction";
            case OPTIMISATION -> "Reversible DNA optimisation";
            case CONSTRAINT -> "Read-only DNA constraint";
        };
        fields.put("description", operation + " for " + String.join(", ", descriptor.targets().stream().sorted().toList())
                + ". " + descriptor.label() + " uses format version " + descriptor.formatVersion() + ".");
        fields.put("dependencies", "Java 17 standard library and org.dnacontainer:dnacontainer-sdk:"
                + AlgorithmPlugin.SDK_VERSION + ".");
        fields.put("buildInstructions", "Use JDK 17 or later with DNAContainer SDK " + AlgorithmPlugin.SDK_VERSION
                + ". From the source directory run java -jar dnacontainer-sdk-" + AlgorithmPlugin.SDK_VERSION
                + ".jar " + file + " --width " + width + " --max-parallelism "
                + scaling.get(scaling.size() - 1).parallelism() + " on the reviewed source in isolation.");
        if (project.sources().size() > 1 || !project.libraries().isEmpty()) {
            fields.put("dependencies", "Java 17, DNAContainer SDK " + AlgorithmPlugin.SDK_VERSION + " and "
                    + project.libraries().size() + " Maven libraries. See the attached project for exact versions and SHA-256.");
            fields.put("buildInstructions", "Compile the attached Java sources together with --release 17 -proc:none, "
                    + "the SDK and the recorded Maven classpath in isolation. Entry class " + project.main() + ".");
        }
        var first = rows.get(0);
        fields.put("examples", "With default settings and " + width + " bases per frame, the byte sequence 0 to 255"
                + " repeated 16 times gives " + first.frames() + " frames. "
                + (first.flagged() >= 0 ? first.flagged() + " frames were flagged."
                : "Decoding restored the original input."));
        fields.put("costModel", "Measured frame counts at width " + width + " with default settings. "
                + rows.stream().map(row -> row.dataset() + " (" + row.bytes() + " bytes) used "
                        + row.frames() + " frames and " + row.bases() + " bases.").collect(Collectors.joining(" ")));
        return fields;
    }

    String matrix() {
        boolean encoder = descriptor.category() == Category.FILE_ENCODER;
        var settings = descriptor.resolve(Map.of());
        int format = descriptor.formatVersion();
        return "DNAContainer SDK matrix v2\n{"
                + "\"sdk\":" + quote(AlgorithmPlugin.SDK_VERSION) + ",\"sha256\":" + quote(hash)
                + ",\"createdAt\":" + quote(createdAt)
                + ",\"profile\":" + quote(BenchmarkProfile.ID) + ",\"seed\":" + BenchmarkProfile.SEED
                + ",\"config\":" + BenchmarkProfile.configJson(format, width, settings)
                + ",\"configSha256\":" + quote(BenchmarkProfile.configSha256(format, width, settings))
                + ",\"parameterSchema\":" + ParameterSchema.json(descriptor.parameters())
                + ",\"parameterChecks\":" + ParameterSchema.checkCount(descriptor.parameters())
                + ",\"algorithmId\":" + quote(descriptor.id()) + ",\"version\":" + quote(descriptor.implementationVersion())
                + ",\"category\":" + quote(category()) + ",\"java\":" + Runtime.version().feature()
                + ",\"width\":" + width + ",\"warmups\":" + ExportBenchmark.WARMUPS + ",\"runs\":" + ExportBenchmark.RUNS
                + ",\"checks\":[" + checks.stream().map(SubmissionExport::quote).collect(Collectors.joining(",")) + "]"
                + ",\"project\":{\"files\":" + project.sources().size() + ",\"sourceBytes\":" + project.sourceBytes()
                + ",\"classes\":" + classes + ",\"compileMs\":" + compileMs
                + ",\"libraries\":" + project.libraries().size() + ",\"libraryBytes\":" + project.libraryBytes() + "}"
                + ",\"runtime\":" + environment.json()
                + ",\"scaling\":[" + scaling.stream().map(ExportReport::levelJson).collect(Collectors.joining(",")) + "]"
                + ",\"reference\":" + quote(reference())
                + ",\"secondaryReference\":" + quote(encoder ? DIRECT : "")
                + ",\"rows\":[" + rows.stream().map(ExportReport::rowJson).collect(Collectors.joining(",")) + "]}";
    }

    private static String levelJson(ExportScaling.Level level) {
        return "{\"parallelism\":" + level.parallelism() + ",\"forwardNs\":" + level.forwardNs()
                + ",\"reverseNs\":" + level.reverseNs() + ",\"forwardMadNs\":" + level.forwardMadNs()
                + ",\"reverseMadNs\":" + level.reverseMadNs() + "}";
    }

    private static String rowJson(ExportBenchmark.Row row) {
        return "{\"dataset\":" + quote(row.dataset()) + ",\"bytes\":" + row.bytes()
                + ",\"batches\":" + row.batches()
                + ",\"inputSha256\":" + quote(row.inputSha256())
                + ",\"frames\":" + row.frames() + ",\"bases\":" + row.bases()
                + ",\"forwardNs\":" + row.forwardNs() + ",\"reverseNs\":" + row.reverseNs()
                + ",\"flagged\":" + row.flagged() + ",\"fault\":" + quote(row.fault())
                + ",\"referenceFrames\":" + row.referenceFrames()
                + ",\"referenceForwardNs\":" + row.referenceForwardNs()
                + ",\"referenceReverseNs\":" + row.referenceReverseNs()
                + ",\"stats\":" + statsJson(row.stats())
                + (row.referenceStats() == null ? "" : ",\"referenceStats\":" + statsJson(row.referenceStats()))
                + (row.secondary() == null ? "" : ",\"secondary\":" + secondaryJson(row.secondary())) + "}";
    }

    private static String statsJson(ExportBenchmark.Stats stats) {
        return "{\"forwardMinNs\":" + stats.forwardMinNs() + ",\"forwardMaxNs\":" + stats.forwardMaxNs()
                + ",\"reverseMinNs\":" + stats.reverseMinNs() + ",\"reverseMaxNs\":" + stats.reverseMaxNs()
                + ",\"forwardMadNs\":" + stats.forwardMadNs() + ",\"reverseMadNs\":" + stats.reverseMadNs()
                + ",\"allocatedBytes\":" + stats.allocatedBytes() + "}";
    }

    private static String secondaryJson(ExportBenchmark.Reference other) {
        return "{\"frames\":" + other.frames() + ",\"forwardNs\":" + other.forwardNs()
                + ",\"reverseNs\":" + other.reverseNs() + ",\"stats\":" + statsJson(other.stats()) + "}";
    }

    void printSummary() {
        System.out.println(descriptor.label() + " " + descriptor.implementationVersion() + " / " + width + " bases");
        System.out.printf(Locale.ROOT, "Java files: %d, compiled classes: %d in %d ms, libraries: %d (%d bytes)%n",
                project.sources().size(), classes, compileMs, project.libraries().size(), project.libraryBytes());
        checks.forEach(check -> System.out.println("PASS  " + check));
        if (!descriptor.parameters().isEmpty())
            System.out.println("PASS  " + ParameterSchema.checkCount(descriptor.parameters()) + " parameter cases");
        System.out.printf(Locale.ROOT, "%s %s, %d processors available%s, Java %s (%s)%n",
                environment.os(), environment.arch(), environment.processors(),
                environment.cpu().isEmpty() ? "" : " / " + environment.cpu(), environment.javaVersion(), environment.vm());
        System.out.printf(Locale.ROOT, "%s, seed %d, %d warm-ups per round, %d runs per batch.%n",
                BenchmarkProfile.ID, BenchmarkProfile.SEED, ExportBenchmark.WARMUPS, ExportBenchmark.RUNS);
        System.out.println("Median [min..max] and median absolute deviation (MAD) in ms. Allocation covers the measuring thread only.");
        for (var row : rows) {
            var stats = row.stats();
            System.out.printf(Locale.ROOT, "%s (%d bytes)  %d runs  %d frames  %s%n", row.dataset(), row.bytes(),
                    row.batches() * ExportBenchmark.RUNS, row.frames(),
                    stats.allocatedBytes() < 0 ? "allocation unavailable" : stats.allocatedBytes() + " B allocated");
            if (row.reverseNs() == 0) {
                System.out.printf(Locale.ROOT, "  Evaluate %s  %d flagged%n",
                        timing(row.forwardNs(), stats.forwardMinNs(), stats.forwardMaxNs(), stats.forwardMadNs()), row.flagged());
            } else {
                System.out.printf(Locale.ROOT, "  Encode %s  Decode %s  %.3f bits/base  Fault %s%n",
                        timing(row.forwardNs(), stats.forwardMinNs(), stats.forwardMaxNs(), stats.forwardMadNs()),
                        timing(row.reverseNs(), stats.reverseMinNs(), stats.reverseMaxNs(), stats.reverseMadNs()),
                        8.0 * row.bytes() / row.bases(), row.fault());
            }
            if (row.referenceFrames() > 0)
                compare(row, reference(), row.referenceForwardNs(), row.referenceReverseNs());
            if (row.secondary() != null)
                compare(row, DIRECT, row.secondary().forwardNs(), row.secondary().reverseNs());
        }
        System.out.printf(Locale.ROOT, "CPU scaling on %s (%d input bytes), %d warm-ups and %d runs per level.%n",
                ExportScaling.SAMPLE.label(), ExportScaling.SAMPLE.bytes(), ExportBenchmark.WARMUPS, ExportBenchmark.RUNS);
        var single = scaling.get(0);
        for (var level : scaling) {
            scalingLine(level.parallelism(), level.reverseNs() == 0 ? "Evaluate" : "Encode",
                    level.forwardNs(), single.forwardNs());
            if (level.reverseNs() > 0) scalingLine(level.parallelism(), "Decode", level.reverseNs(), single.reverseNs());
        }
    }

    private static void scalingLine(int cpus, String operation, long ns, long baseline) {
        double speedup = (double) baseline / ns;
        double throughput = ExportScaling.SAMPLE.bytes() * 1e9 / ns / (1 << 20);
        System.out.printf(Locale.ROOT, "  %d CPU  %s  %.2f MiB/s  %.2fx speedup  %.1f%% efficiency%n",
                cpus, operation, throughput, speedup, 100 * speedup / cpus);
    }

    private static String timing(long median, long min, long max, long mad) {
        return String.format(Locale.ROOT, "%.4f [%.4f..%.4f] MAD %.4f", median / 1e6, min / 1e6, max / 1e6, mad / 1e6);
    }

    private static void compare(ExportBenchmark.Row row, String name, long forward, long reverse) {
        if (row.reverseNs() == 0) {
            System.out.printf(Locale.ROOT, "  Speed vs %s  evaluate %.2fx%n", name, (double) forward / row.forwardNs());
            return;
        }
        System.out.printf(Locale.ROOT, "  Speed vs %s  encode %.2fx  decode %.2fx%n", name,
                (double) forward / row.forwardNs(), (double) reverse / row.reverseNs());
    }
}
