package org.dnacontainer.sdk;

import org.dnacontainer.sdk.testing.SubmissionExport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SubmissionExportTest {
    @TempDir Path temp;

    private static Descriptor descriptor(Category category) {
        return new Descriptor("org.example.test", "Ünicode example", category, 1, "1.2.3",
                Set.of("native", "classic"), Set.of("payload"),
                List.of(new Parameter("limit", "Size", "integer", "2", 1L, 3L)), false);
    }

    private static Path sample(String name) {
        return Path.of("src/test/java/org/dnacontainer/sdk/example/" + name + ".java");
    }

    private Path moduleSource() throws IOException {
        Files.writeString(temp.resolve("pom.xml"), "<project/>");
        var folder = Files.createDirectories(temp.resolve("src/main/java/org/dnacontainer/sdk/example"));
        return Files.copy(sample("LengthLimit"), folder.resolve("LengthLimit.java"));
    }

    private static String console(Executable action) throws Throwable {
        var previous = System.out;
        var bytes = new ByteArrayOutputStream();
        try (var capture = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            action.execute();
        } finally {
            System.setOut(previous);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    @ResourceLock(Resources.SYSTEM_OUT)
    void showsTheSdkAndExportFormatWithoutRunningAnAlgorithm() throws Throwable {
        String version = console(() -> SubmissionExport.main(new String[]{"--version"}));
        assertEquals("DNAContainer SDK " + AlgorithmPlugin.SDK_VERSION + " (dna-submission-v3)", version.strip());
    }

    @Test
    @ResourceLock(Resources.SYSTEM_OUT)
    void moduleDefaultsAreUtf8AndExplicitOptionsWin() throws Throwable {
        var request = SubmissionExport.from(moduleSource());
        var properties = Files.writeString(temp.resolve("submission.properties"),
                "\uFEFFauthors=Zoë Muster\nlicense=MIT\ndescription=First\\nSecond\n");
        var output = temp.resolve("target/LengthLimit/submission.json");
        String summary = console(request::export);
        String json = Files.readString(output);
        assertTrue(summary.contains("DNAContainer SDK " + AlgorithmPlugin.SDK_VERSION + " (dna-submission-v3)"));
        assertTrue(summary.contains("ready for import"));
        assertTrue(json.contains("\"authors\": \"Zoë Muster\""));
        assertTrue(json.contains("\"license\": \"MIT\""));
        assertTrue(json.contains("\"description\": \"First\\nSecond\""));
        assertFalse(json.contains("rightsConfirmed"));

        Files.writeString(properties, "authors=Other\nlicense=MIT\ninstitution=Université\n");
        request.authors("Author").license("Apache-2.0").export(output);
        String updated = Files.readString(output);
        assertTrue(updated.contains("\"authors\": \"Author\""));
        assertTrue(updated.contains("\"license\": \"Apache-2.0\""));
        assertTrue(updated.contains("\"institution\": \"Université\""));
        assertFalse(updated.contains("Zoë Muster") || updated.contains("Other"));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_OUT)
    void previewsIdentifyMissingFieldsAndNeverSearchOutsideTheSourceModule() throws Throwable {
        Path source = moduleSource();
        Path properties = Files.writeString(temp.resolve("submission.properties"), "authors=Local author\n");
        Path output = temp.resolve("submission.json");
        String partial = console(() -> SubmissionExport.from(source).export(output));
        assertTrue(partial.contains("Preview only. Missing license.") && partial.contains("submission.properties"));
        assertFalse(partial.contains("ready for import"));
        assertTrue(Files.readString(output).contains("\"authors\": \"Local author\""));

        Path standalone = Files.copy(source, Files.createDirectories(temp.resolve("loose")).resolve("LengthLimit.java"));
        Files.writeString(properties, "authors=Parent\nlicense=MIT\n");
        String preview = console(() -> SubmissionExport.from(standalone).export(output));
        assertTrue(preview.contains("Missing authors and license.") && preview.contains("--authors"));
        assertFalse(preview.contains("submission.properties"));
        String json = Files.readString(output);
        assertTrue(json.contains("DNAContainer SDK matrix v2"));
        assertFalse(json.contains("\"authors\"") || json.contains("\"license\""));
    }

    @Test
    void invalidModulePropertiesCannotOverwriteAnEarlierExport() throws IOException {
        var request = SubmissionExport.from(moduleSource());
        Path properties = temp.resolve("submission.properties");
        Path output = Files.writeString(temp.resolve("submission.json"), "earlier");
        for (String invalid : List.of("rightsConfirmed=true", "source=override", "authors=Line\\nBreak",
                "license=" + "a".repeat(101), "authors=\\uXYZ0", "#" + "x".repeat(65536))) {
            Files.writeString(properties, invalid);
            var failure = assertThrows(IllegalArgumentException.class, () -> request.export(output));
            assertTrue(failure.getMessage().contains("submission.properties"));
        }
        Files.write(properties, new byte[]{(byte) 0xff});
        assertThrows(IllegalArgumentException.class, () -> request.export(output));
        assertEquals("earlier", Files.readString(output));
    }

    @Test
    void compilesAndChecksAllCategoriesWithoutAnyPriorBuildOrXml() throws Exception {
        for (var entry : Map.of("ByteFrames", "ENCODER", "TripleCopy", "ECC",
                "SwapPairs", "OPTIMISATION", "LengthLimit", "CONSTRAINT").entrySet()) {
            var name = entry.getKey();
            var source = sample(name);
            var file = temp.resolve(name + "/submission.json");
            SubmissionExport.from(source).export(file);
            String json = Files.readString(file);
            assertTrue(json.contains("\"schema\": \"dna-submission-v3\""));
            assertTrue(json.contains("\"category\": \"" + entry.getValue() + "\""));
            assertTrue(json.contains("\"backends\": [\"classic\",\"native\"]"));
            assertTrue(json.contains("DNAContainer SDK matrix v2"));
            if (name.equals("LengthLimit")) {
                assertTrue(json.contains("\\\"parameterSchema\\\":[{\\\"name\\\":\\\"limit\\\""));
                assertTrue(json.contains("\\\"parameterChecks\\\":7"));
            } else assertTrue(json.contains("\\\"parameterSchema\\\":[],\\\"parameterChecks\\\":0"));
            assertTrue(json.contains("All byte values") && json.contains("Zeros") && json.contains("Seeded random"));
            assertTrue(json.contains("cancellation"));
            assertEquals(name.equals("ByteFrames"), json.contains("RotatingTre (SDK, portable v1)"));
            assertEquals(name.equals("ByteFrames"), json.contains("Direct two-bit (SDK)"));
            for (String part : List.of("runtime", "javaVersion", "processors", "os", "arch", "vm",
                    "forwardMinNs", "forwardMaxNs", "reverseMinNs", "reverseMaxNs", "allocatedBytes", "batches"))
                assertTrue(json.contains("\\\"" + part + "\\\""), part);
            assertFalse(json.contains("user.home") || json.contains("java.class.path"));
            assertTrue(json.contains("\"costModel\"") && json.contains("\"buildInstructions\""));
            assertFalse(json.contains("rightsConfirmed") || json.contains("\"authors\"") || json.contains("\"license\""));
            assertFalse(json.contains(temp.toString()));
        }
    }

    @Test
    void includesOnlyRequestedAttributionAndPassingJUnitTotals() throws Exception {
        String program = Files.readString(sample("LengthLimit")).replace("\r\n", "\n");
        Path source = Files.writeString(temp.resolve("LengthLimit.java"), "\uFEFF" + program.replace("\n", "\r\n"));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(program.getBytes(StandardCharsets.UTF_8)));
        Path report = Files.writeString(temp.resolve("TEST-Example.xml"), """
                <testsuite tests="4" errors="0" failures="0" skipped="0" name="PRIVATE">
                  <properties><property name="directory" value="PRIVATE"/></properties>
                  <testcase name="PRIVATE"/><testcase/><testcase/><testcase/>
                </testsuite>
                """);
        var descriptor = new org.dnacontainer.sdk.example.LengthLimit().descriptor();
        Path file = temp.resolve("submission.json");
        SubmissionExport.write(file, descriptor, source, report,
                Map.of("authors", "A. Example", "license", "MIT", "description", "A\nB"));
        String json = Files.readString(file);
        assertTrue(json.contains("\"description\": \"A\\nB\""));
        assertTrue(json.contains("\"authors\": \"A. Example\""));
        assertTrue(json.contains("\"license\": \"MIT\""));
        assertTrue(json.contains("\"sourceSha256\": \"" + hash + "\""));
        assertTrue(json.contains("tests 4, failures 0, errors 0, skipped 0"));
        assertFalse(json.contains("PRIVATE"));
        assertThrows(IllegalArgumentException.class, () ->
                SubmissionExport.write(file, descriptor(Category.CONSTRAINT), source, report, Map.of()));
        assertEquals(json, Files.readString(file));
    }

    @Test
    void failureBlocksExportAndPreservesPreviousSuccessfulDraft() throws Exception {
        Path file = temp.resolve("submission.json");
        Path source = temp.resolve("LengthLimit.java");
        var program = Files.readString(sample("LengthLimit"));
        Files.writeString(source, program.replace("AlgorithmPlugin.checkCancelled();", ""));
        var failure = assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).export(file));
        assertTrue(failure.getMessage().contains("cancellation"), failure.getMessage());
        assertFalse(Files.exists(file));
        Files.writeString(source, program);
        SubmissionExport.from(source).authors("Example").license("MIT").cpu("Example CPU 2.0").export(file);
        var previous = Files.readString(file);
        assertTrue(previous.contains("Example") && previous.contains("MIT"));
        assertTrue(previous.contains("Example CPU 2.0"));
        Files.writeString(source, "broken");
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).export(file));
        assertEquals(previous, Files.readString(file));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).width(6));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).cpu("bad\nmodel"));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).cpu("\u202emodel"));
        assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).cpu("X".repeat(121)));
    }

    @Test
    void aDecoderCannotDependOnStaticFieldsLeftByTheEncoder() throws Exception {
        String program = Files.readString(sample("ByteFrames"))
                .replace("public List<String> encodeFrames(byte[] data) {",
                        "public List<String> encodeFrames(byte[] data) { encoded = true;")
                .replace("private record Ordered(int width)", "private static boolean encoded;\n    private record Ordered(int width)")
                .replace("byte[] result = decodeChunk(size, frames);",
                        "if (!encoded) throw new IllegalStateException(\"Needs encoder state\");\n"
                                + "            byte[] result = decodeChunk(size, frames);");
        var source = Files.writeString(temp.resolve("ByteFrames.java"), program);
        var destination = temp.resolve("submission.json");
        var error = assertThrows(IllegalArgumentException.class, () -> SubmissionExport.from(source).export(destination));
        assertTrue(error.getMessage().contains("Needs encoder state"), error::getMessage);
        assertFalse(Files.exists(destination));
    }

    @Test
    void additionalJUnitReportMustBeGreen() throws Exception {
        for (String counts : List.of("0 0 0 0", "2 1 0 0", "2 0 1 0", "2 0 0 1")) {
            String[] n = counts.split(" ");
            String xml = "<testsuite tests='%s' failures='%s' errors='%s' skipped='%s'/>".formatted((Object[]) n);
            var report = Files.writeString(temp.resolve("suite.xml"), xml);
            var plugin = new org.dnacontainer.sdk.example.LengthLimit();
            assertThrows(IllegalArgumentException.class, () -> SubmissionExport.write(temp.resolve("submission.json"),
                    plugin.descriptor(), sample("LengthLimit"), report, Map.of()));
        }
        assertFalse(Files.exists(temp.resolve("submission.json")));
    }

    @Test
    void rejectsInventedJUnitTotalsEvenWithZeroFailures() throws Exception {
        var source = sample("LengthLimit");
        var descriptor = new org.dnacontainer.sdk.example.LengthLimit().descriptor();
        for (String body : List.of("", "<testcase/>", "<testcase/><testcase/><testcase/>",
                "<testcase/><testcase><failure/></testcase>",
                "<testcase/><testsuite><testcase/></testsuite>")) {
            var report = Files.writeString(temp.resolve("suite.xml"),
                    "<testsuite tests='2' failures='0' errors='0' skipped='0'>" + body + "</testsuite>");
            assertThrows(IllegalArgumentException.class, () -> SubmissionExport.write(temp.resolve("submission.json"),
                    descriptor, source, report, Map.of()));
        }
        assertFalse(Files.exists(temp.resolve("submission.json")));
    }

    @Test
    void rejectsUnusableInputsBeforeWriting() throws IOException {
        Path source = Files.writeString(temp.resolve("Example.java"), "class Example {}");
        Path file = temp.resolve("submission.json");
        Path report = temp.resolve("TEST-Example.xml");
        var descriptor = descriptor(Category.CONSTRAINT);
        for (String invalid : List.of("<testsuites/>", "<testsuite/>",
                "<testsuite tests='1' errors='0' failures='0' skipped='0'>",
                "<testsuite tests='1' errors='1' failures='1' skipped='0'/>",
                "<!DOCTYPE testsuite><testsuite tests='1' errors='0' failures='0' skipped='0'/>")) {
            Files.writeString(report, invalid);
            assertThrows(IllegalArgumentException.class, () ->
                    SubmissionExport.write(file, descriptor, source, report, Map.of()));
        }
        Files.writeString(report, "<testsuite tests='1' errors='0' failures='0' skipped='0'/>");
        for (var notes : List.of(Map.of("algorithmId", "override"), Map.of("authors", "A\nB"),
                Map.of("rightsConfirmed", "true"), Map.of("license", "x".repeat(101)))) {
            assertThrows(IllegalArgumentException.class, () ->
                    SubmissionExport.write(file, descriptor, source, report, notes));
        }
        Files.writeString(source, "é".repeat(131073));
        assertThrows(IllegalArgumentException.class, () ->
                SubmissionExport.write(file, descriptor, source, report, Map.of()));
        assertFalse(Files.exists(file));
    }
}
