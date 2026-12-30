package org.dnacontainer.sdk.testing;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/** Render actionable CLI messages without echoing user input, compiler output or plugin exceptions. */
final class ExportDiagnostics {
    private ExportDiagnostics() {}

    private static final Pattern LOCATION = Pattern.compile("^Cannot compile ([^\\r\\n]{1,250}\\.java) at line (\\d{1,8}):");

    static String message(Throwable failure, Path output) {
        String warning = staleWarning(output);
        return "Export stopped. " + explain(failure) + (warning.isEmpty() ? "" : System.lineSeparator() + warning);
    }

    static String staleWarning(Path output) {
        if (output == null || !Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS)) return "";
        return "Previous export still exists. Do not upload it as the result of this run. "
                + "Fix the issue and export again.";
    }

    private static String explain(Throwable failure) {
        if (failure instanceof ExportSafety.Finding) return failure.getMessage();
        if (failure.getCause() instanceof ExportSafety.Finding finding) return finding.getMessage();
        if (failure instanceof CharacterCodingException)
            return "Save Java sources and submission.properties as UTF-8, then try again.";
        if (failure instanceof InvalidPathException || failure instanceof AccessDeniedException)
            return "Check the paths. The Java sources must be readable and the output folder writable.";

        String message = failure.getMessage() == null ? "" : failure.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("--max-parallelism"))
            return "Set --max-parallelism to a whole number from 1 through 8.";
        if (lower.startsWith("sdk check failed: parallel output") || lower.startsWith("parallel check failed"))
            return "Check the plugin at different CPU budgets. Frame order, sizing, content and constraint masks "
                    + "must stay identical. Each decoder must read frames from every budget.";
        if (lower.startsWith("sdk check failed: parameter '"))
            return "SDK parameter check failed. Test each declared bound, boolean and choice with all other settings "
                    + "at their defaults. Fix the algorithm or narrow the allowed values in its descriptor.";
        if (lower.contains("512 kib") || lower.contains("64 java"))
            return "Keep the project within 64 Java files and 512 KiB of combined source. Check the helpers used by your entry class.";
        if (lower.contains("50 mib") || lower.contains("256 runtime libraries"))
            return "Reduce runtime dependencies to at most 256 JARs and 50 MiB in total. Check the Maven dependency tree.";
        if (lower.contains("1 mib") || lower.contains("640 kib"))
            return "Reduce the source, dependencies or metadata. The complete export must fit within 1 MiB.";
        if (lower.startsWith("cannot compile")) {
            var location = LOCATION.matcher(message);
            String where = location.find() ? ExportSafety.location(location.group(1)) + " at line " + location.group(2)
                    : "the Java source";
            return "Cannot compile " + where + ". Check the compiler errors in your IDE. Use Java 17 APIs, "
                    + "put helpers under src/main/java and declare libraries in the module pom.xml.";
        }
        if (lower.contains("full jdk")) return "Run the export with a full JDK 17 or newer, including javac.";
        if (lower.contains("class-path"))
            return "A JAR refers to a location outside the project. Check its manifest Class-Path and Maven dependencies.";
        if (lower.contains("dependency changed"))
            return "A dependency changed during export. Wait for Maven to finish and export again.";
        if (lower.contains("maven") || lower.contains("pom.xml") || failure instanceof LinkageError)
            return "Check the module pom.xml and Maven installation. Set MAVEN_HOME if needed, "
                    + "install the SDK locally and run mvn test in the module.";
        if (lower.startsWith("sdk check failed") || failure instanceof AssertionError) {
            if (lower.contains("cancellation"))
                return "SDK check failed. Verify concurrent calls and call AlgorithmPlugin.checkCancelled() at entry and in long loops.";
            if (lower.contains("descriptor"))
                return "SDK check failed. Match the plugin contract, category and target to the descriptor. Verify default settings.";
            if (lower.contains("sizing") || lower.contains("ordered"))
                return "SDK check failed. Verify frame counts, sizing checkpoints and independent decoding at each tested width.";
            return "SDK check failed. Run your plugin tests locally. Check deterministic output, independent decoding and invalid inputs.";
        }
        if (lower.contains("submission.properties") || lower.contains("submission notes"))
            return "Check the supported keys, field lengths and UTF-8 encoding against submission.properties.example.";
        if (lower.contains("doi")) return "Enter the DOI without the URL prefix, for example 10.1234/example.";
        if (lower.contains("project url") || failure.getCause() instanceof java.net.URISyntaxException)
            return "Use an HTTPS project URL without credentials.";
        if (lower.contains("cpu model")) return "Use a short, single-line CPU label without private details.";
        if (failure instanceof NumberFormatException || lower.contains("multiple of four"))
            return "Set --width to a multiple of four from 8 through 4096, for example --width 192.";
        if (lower.contains("option") || lower.contains("json output"))
            return "Check --help for the supported options. Supply one value per option and an output path ending in .json.";
        if (lower.contains("community id") || lower.contains("descriptor"))
            return "Check the descriptor. Use a valid community ID, a version such as 1.0.0 and supported backends.";
        if (lower.contains("constructor") || lower.contains("class") || lower.contains("instantiate"))
            return "Use a public plugin class with a public no-argument constructor. Match its package and source path.";
        if (failure instanceof IOException || lower.contains("java file"))
            return "Check the Java source path and permissions. Save the source as UTF-8 and choose a writable output folder.";
        return "Check the SDK settings and run the plugin tests locally. See Troubleshooting in the SDK README.";
    }
}
