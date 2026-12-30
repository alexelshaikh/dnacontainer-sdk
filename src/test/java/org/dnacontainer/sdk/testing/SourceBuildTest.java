package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.example.ByteFrames;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class SourceBuildTest {
    @TempDir Path temp;
    private static final String PKG = "org/dnacontainer/sdk/example/";

    // Both ByteFrames and ByteFrames$Ordered already exist on the test classpath.
    private static final String SOURCE = """
            package org.dnacontainer.sdk.example;
            import org.dnacontainer.sdk.*;
            import java.util.*;
            public class ByteFrames implements AlgorithmPlugin {
                private record Ordered(String id) {}
                public Descriptor descriptor() {
                    return new Descriptor(new Ordered("org.example.fresh").id(), "Fresh build",
                            Category.FILE_ENCODER, 1, "1.0.0", Set.of("classic"), Set.of("file"), List.of(), false);
                }
            }
            """;

    @Test
    void loadsTheSubmittedClassAndItsNestedClassOnEachBuild() throws Exception {
        for (String id : List.of("org.example.fresh", "org.example.revised")) {
            String result = SourceBuild.run("ByteFrames.java", SOURCE.replace("org.example.fresh", id), plugin -> {
                assertEquals(ByteFrames.class.getName(), plugin.getClass().getName());
                assertNotSame(ByteFrames.class, plugin.getClass());
                var reader = SourceBuild.fresh(plugin);
                assertNotSame(plugin.getClass().getClassLoader(), reader.getClass().getClassLoader());
                assertEquals(plugin.descriptor(), reader.descriptor());
                return plugin.descriptor().id();
            });
            assertEquals(id, result);
        }
    }

    @Test
    void reportsCompileErrorsAndExcludesTheAuthorsClasspathAndNewerJdkApis() {
        for (String field : List.of("int x = ;", "LengthLimit other;", "Object x = List.of().getFirst();",
                "org.dnacontainer.sdk.testing.SubmissionExport tool;")) {
            String source = SOURCE.replace("private record", field + "\n    private record");
            var failure = assertThrows(IllegalArgumentException.class, () ->
                    SourceBuild.run("ByteFrames.java", source, plugin -> fail("Invalid source was executed.")));
            assertTrue(failure.getMessage().contains("ByteFrames.java at line 5"), failure::getMessage);
        }
    }

    @Test
    void requiresTheMatchingPublicConcretePluginAndPublicNoArgConstructor() {
        for (String source : List.of("package org.dnacontainer.sdk.example; class Other {}",
                "public class ByteFrames {}", SOURCE.replace("public class", "class"),
                SOURCE.replace("public class", "public abstract class"),
                SOURCE.replace("private record", "private ByteFrames() {} private record"))) {
            var failure = assertThrows(IllegalArgumentException.class, () ->
                    SourceBuild.run("ByteFrames.java", source, plugin -> fail("Invalid plugin was executed.")));
            assertTrue(failure.getMessage().contains("ByteFrames"));
        }
    }

    @Test
    void propagatesTheActionFailureUnchanged() {
        var failure = new IllegalStateException("Check failed.");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                SourceBuild.run("ByteFrames.java", SOURCE, plugin -> { throw failure; })));
    }

    private Path write(String relative, String text) throws IOException {
        var target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        return Files.writeString(target, text);
    }

    @Test
    void capturesOnlyTransitiveJavaSourcesReadByTheCompiler() throws Exception {
        String program = SOURCE.replace("\"org.example.fresh\"", "Helper.id()");
        Path entry = write(PKG + "ByteFrames.java", program);
        String helper = """
                package org.dnacontainer.sdk.example;
                class Helper { static String id() { return extra.impl.Identity.id(); } }
                """;
        String identity = """
                package extra.impl;
                public class Identity { public static String id() { return "org.example.helper"; } }
                """;
        write(PKG + "Helper.java", "\uFEFF" + helper.replace("\n", "\r\n"));
        write("extra/impl/Identity.java", identity);
        write(PKG + "PrivateExample.java", "do not compile or export");
        write("extra/impl/Unused.java", "x".repeat(512 * 1024));

        var result = SourceBuild.run(entry, temp, List.of(), (plugin, build) -> {
            assertEquals("org.example.helper", plugin.descriptor().id());
            assertEquals(plugin.descriptor(), SourceBuild.fresh(plugin).descriptor());
            return build;
        });
        assertEquals(Map.of(PKG + "ByteFrames.java", program, PKG + "Helper.java", helper,
                "extra/impl/Identity.java", identity), result.sources());
        assertEquals(4, result.classes());
        assertTrue(result.compileMs() >= 0);

        // A loose file has no implicit source root, even if siblings exist.
        assertThrows(IllegalArgumentException.class, () ->
                SourceBuild.run(entry, null, List.of(), (p, b) -> fail()));
    }

    @Test
    void isolatesTestClassesAndChecksThatTheSelectedFileMatchesItsPackage() throws Exception {
        var file = write("elsewhere/ByteFrames.java", SOURCE);
        assertThrows(IllegalArgumentException.class, () -> SourceBuild.run(file, temp, List.of(), (p, b) -> fail()));
        var previousLoader = Thread.currentThread().getContextClassLoader();
        SourceBuild.run(file, null, List.of(), (plugin, build) -> {
            assertEquals(Map.of(PKG + "ByteFrames.java", SOURCE), build.sources());
            var loader = plugin.getClass().getClassLoader();
            assertSame(loader, Thread.currentThread().getContextClassLoader());
            for (String type : List.of("org.junit.jupiter.api.Test", "org.dnacontainer.sdk.example.LengthLimit",
                    "org.dnacontainer.sdk.testing.SourceBuild", "org.dnacontainer.sdk.ContractTest"))
                assertThrows(ClassNotFoundException.class, () -> loader.loadClass(type));
            return null;
        });
        assertSame(previousLoader, Thread.currentThread().getContextClassLoader());
    }

    @Test
    void enforcesCombinedSourceSizeAndCount() throws Exception {
        Path main = write(PKG + "ByteFrames.java", SOURCE.replace("private record", "Helper h; private record"));
        write(PKG + "Helper.java", "x".repeat(512 * 1024));
        var oversized = assertThrows(IllegalArgumentException.class, () ->
                SourceBuild.run(main, temp, List.of(), (p, b) -> fail()));
        assertTrue(oversized.getMessage().contains("512 KiB"), oversized::getMessage);

        var fields = new StringBuilder();
        for (int i = 0; i < 64; i++) {
            write(PKG + "Type" + i + ".java", "package org.dnacontainer.sdk.example; class Type" + i + " {}");
            fields.append("Type").append(i).append(" field").append(i).append(";\n");
        }
        write(PKG + "ByteFrames.java", SOURCE.replace("private record", fields + "private record"));
        var tooMany = assertThrows(IllegalArgumentException.class, () ->
                SourceBuild.run(main, temp, List.of(), (p, b) -> fail()));
        assertTrue(tooMany.getMessage().contains("64 Java files"), tooMany::getMessage);
    }

    @Test
    void compilesAndLoadsExactDependenciesWithIndependentState() throws Exception {
        var helper = write("lib/Counter.java", """
                package lib;
                public class Counter {
                    private static int i;
                    public static String id() { return "org.example.jar" + ++i; }
                }
                """);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-proc:none", "--release", "17", "-d", temp.toString(), helper.toString()));
        Path jar = temp.resolve("helper.jar");
        try (var zip = new JarOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new JarEntry("lib/Counter.class"));
            Files.copy(temp.resolve("lib/Counter.class"), zip);
            zip.closeEntry();
        }
        Path main = write("ByteFrames.java", SOURCE.replace("\"org.example.fresh\"", "lib.Counter.id()"));
        assertThrows(IllegalArgumentException.class, () ->
                SourceBuild.run(main, null, List.of(), (p, b) -> fail()));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        SourceBuild.run(main, null, List.of(jar), (plugin, build) -> {
            assertEquals(1, build.sources().size());
            assertEquals(2, build.classes());
            assertEquals(List.of(hash), build.libraryHashes());
            assertEquals("org.example.jar1", plugin.descriptor().id());
            assertEquals("org.example.jar2", plugin.descriptor().id());
            assertEquals("org.example.jar1", SourceBuild.fresh(plugin).descriptor().id());
            return null;
        });
    }

    @Test
    void cannotLoadUndeclaredLibrariesOutsideTheStagedDirectory() throws Exception {
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, "../unexpected.jar");
        Path jar = temp.resolve("helper.jar");
        try (var zip = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            zip.finish();
        }
        Path main = write("ByteFrames.java", SOURCE);
        var failure = assertThrows(IOException.class, () ->
                SourceBuild.run(main, null, List.of(jar), (p, b) -> fail()));
        assertTrue(failure.getMessage().contains("Class-Path"));
    }
}
