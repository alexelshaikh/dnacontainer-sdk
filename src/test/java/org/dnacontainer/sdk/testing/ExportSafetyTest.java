package org.dnacontainer.sdk.testing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ExportSafetyTest {
    @TempDir Path temp;

    @Test
    void reportsOnlySourceLocationOrMetadataField() {
        String example = "synthetic" + "X".repeat(36);
        for (String line : List.of(
                "String %s = \"%s\";".formatted("API_KEY", example),
                "// %s=%s".formatted("DB_PASSWORD", example),
                "// Authorization: Bearer " + example,
                "https://local:" + example + "@example.invalid/",
                "https://example.invalid/?%s=%s".formatted("access_token", example),
                "ghp_" + example, "-----BEGIN %s-----".formatted("PRIVATE KEY") + example)) {
            var failure = assertThrows(ExportSafety.Finding.class,
                    () -> ExportSafety.source("example/Algo.java", "package example;\n\n" + line));
            assertTrue(failure.getMessage().contains("Algo.java at line 3"));
            assertFalse(failure.getMessage().contains(example));
            var metadata = assertThrows(ExportSafety.Finding.class,
                    () -> ExportSafety.metadata(Map.of("description", "Details\n" + line)));
            String hint = ExportDiagnostics.message(metadata, null);
            assertTrue(hint.contains("the description field"));
            assertFalse(hint.contains(example));
        }
    }

    @Test
    void permitsOrdinaryAlgorithmsMetadataAndIndirectReferences() {
        ExportSafety.source("Example.java", """
                String %s = System.getenv("API_KEY");
                String %s = readPassword();
                String %s = "ACGTACGTACGTACGTACGT";
                String checksum = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
                // No password or secret is required.
                """.formatted("apiKey", "password", "token"));
        ExportSafety.metadata(Map.of("authors", "A. Example <author@example.invalid>",
                "projectUrl", "https://example.invalid/source?a=b#algorithm",
                "examples", "%s=ACGTACGTACGT, secret length 16".formatted("token"),
                "dependencies", "com.example:api-key-utils:1.0.0"));
    }

    @Test
    void stopsOnAReferencedHelperBeforeLoadingTheEntryClass() throws Exception {
        Path pkg = Files.createDirectories(temp.resolve("example"));
        Path main = Files.writeString(pkg.resolve("Sample.java"), """
                package example;
                import org.dnacontainer.sdk.*;
                public class Sample implements AlgorithmPlugin {
                    public Sample() { throw new AssertionError("Entry class was instantiated."); }
                    public Descriptor descriptor() { return Helper.descriptor(); }
                }
                """);
        Files.writeString(pkg.resolve("Helper.java"), """
                package example;
                class Helper {
                    static String %s = "syntheticExampleOnly";
                    static org.dnacontainer.sdk.Descriptor descriptor() { return null; }
                }
                """.formatted("clientSecret"));
        var failure = assertThrows(ExportSafety.Finding.class,
                () -> SourceBuild.run(main, temp, List.of(), (plugin, build) -> fail()));
        assertTrue(failure.getMessage().contains("Helper.java at line 3"));
        assertFalse(failure.getMessage().contains("syntheticExampleOnly"));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void stopsTheExportAndPreservesPreviousBytesForTheSelectedDestination() throws Exception {
        Path main = Files.writeString(temp.resolve("Sample.java"), """
                package example;
                public class Sample { String %s = "syntheticExampleOnly"; }
                """.formatted("apiKey"));
        Path output = Files.writeString(temp.resolve("custom.json"), "previous contents");
        var export = SubmissionExport.from(main);
        assertThrows(ExportSafety.Finding.class,
                () -> export.notes(Map.of("description", "%s=syntheticExampleOnly".formatted("password"))));
        String warning = errors(() -> {
            var failure = assertThrows(ExportSafety.Finding.class, () -> export.export(output));
            assertTrue(failure.getMessage().contains("Sample.java at line 2"));
        });
        assertTrue(warning.contains("Previous export still exists."));
        assertFalse(warning.contains("syntheticExampleOnly"));
        assertEquals("previous contents", Files.readString(output));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void cliWarnsForExplicitDestinationEvenIfAnEarlierOptionIsInvalid() throws Exception {
        String main = temp.resolve("src/main/java/example/Sample.java").toString();
        Path custom = Files.writeString(temp.resolve("custom.json"), "previous contents");
        String warning = errors(() -> assertEquals(1, SubmissionExport.exportCommand(
                new String[]{main, "--width", "invalid", "--output", custom.toString()})));
        assertTrue(warning.contains("--width"));
        assertEquals(1, warning.lines().filter(line -> line.contains("Previous export still exists.")).count());
        assertEquals("previous contents", Files.readString(custom));

        Path folder = Files.createDirectories(temp.resolve("target/Sample"));
        Files.writeString(folder.resolve("submission.json"), "earlier default");
        String message = errors(() -> assertEquals(1, SubmissionExport.exportCommand(
                new String[]{main, "--width", "0", "--output", temp.resolve("absent.json").toString()})));
        assertFalse(message.contains("Previous export"));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void compatibilityApiWarnsEvenIfSuiteValidationFailsBeforeCompilation() throws Exception {
        var descriptor = new org.dnacontainer.sdk.example.ByteFrames().descriptor();
        Path source = temp.resolve("ByteFrames.java");
        Path output = Files.writeString(temp.resolve("submission.json"), "previous contents");
        Path report = Files.writeString(temp.resolve("TEST-Example.xml"), "<testsuites/>");
        String warning = errors(() -> assertThrows(IllegalArgumentException.class, () ->
                SubmissionExport.write(output, descriptor, source, report, Map.of())));
        assertEquals(ExportDiagnostics.staleWarning(output), warning.strip());
        assertEquals("previous contents", Files.readString(output));
    }

    private static String errors(Runnable action) {
        var errors = new ByteArrayOutputStream();
        PrintStream previous = System.err;
        try (var capture = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
            System.setErr(capture);
            action.run();
        } finally {
            System.setErr(previous);
        }
        return errors.toString(StandardCharsets.UTF_8);
    }

    @Test
    void warnsAboutExistingDestinationOnlyAndOmitsArbitraryExceptionText() throws Exception {
        Path output = temp.resolve("custom.json");
        var plugin = new IllegalArgumentException("SDK check failed: concurrent calls and cancellation. private detail");
        assertFalse(ExportDiagnostics.message(plugin, output).contains("Previous export"));
        Files.writeString(output, "previous contents");
        String message = ExportDiagnostics.message(plugin, output);
        assertTrue(message.contains("checkCancelled()"));
        assertTrue(message.contains("Previous export still exists."));
        assertFalse(message.contains("private detail"));
        assertEquals("previous contents", Files.readString(output));
        assertEquals("", ExportDiagnostics.staleWarning(null));
        assertEquals("", ExportDiagnostics.staleWarning(temp));
        var compile = new IllegalArgumentException("Cannot compile /example/Other.java at line 27: private detail");
        String error = ExportDiagnostics.message(compile, null);
        assertTrue(error.contains("Other.java at line 27") && error.contains("src/main/java"));
        assertFalse(error.contains("private detail"));
        assertFalse(ExportDiagnostics.message(new NumberFormatException("private detail"), null).contains("private detail"));
        assertFalse(ExportDiagnostics.message(new AssertionError("private detail"), null).contains("private detail"));
        assertTrue(ExportDiagnostics.message(new IllegalArgumentException("This module needs Maven."), null)
                .contains("MAVEN_HOME"));
    }
}
