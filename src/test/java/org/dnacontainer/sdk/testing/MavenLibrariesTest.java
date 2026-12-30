package org.dnacontainer.sdk.testing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MavenLibrariesTest {
    private static final String HEADER = "The following files have been resolved:";
    @TempDir Path module;

    @Test
    void findsTheSameInstallAsTheWindowsAndPosixWrappers() throws IOException {
        Path cache = module.resolve("custom user home/wrapper/dists");
        Path expected = cache.resolve("apache-maven-3.9.15/9925cc1d");
        Files.writeString(Files.createDirectories(expected.resolve("bin")).resolve("m2.conf"), "");
        assertNull(MavenLibraries.wrapperHome(module, cache, null));
        Path directory = Files.createDirectories(module.resolve(".mvn/wrapper"));
        Files.writeString(directory.resolve("maven-wrapper.properties"),
                "distributionUrl=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.15/apache-maven-3.9.15-bin.zip\n");
        assertEquals(expected, MavenLibraries.wrapperHome(module, cache, null));
        assertNull(MavenLibraries.wrapperHome(module, cache, "https://mirror.example.org"));
    }

    @Test
    void standaloneAndSdkOnlyModulesDoNotNeedMaven() throws IOException {
        assertTrue(MavenLibraries.resolve(null).isEmpty());
        assertTrue(MavenLibraries.resolve(module).isEmpty());
        Path pom = Files.writeString(module.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <dependencies>
                    <dependency><groupId>org.dnacontainer</groupId><artifactId>dnacontainer-sdk</artifactId></dependency>
                    <dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><scope>test</scope></dependency>
                  </dependencies>
                  <build><plugins><plugin><dependencies><dependency/></dependencies></plugin></plugins></build>
                </project>
                """);
        assertTrue(MavenLibraries.resolve(module).isEmpty());
        for (String body : List.of("<profiles/>", "<parent/>",
                "<dependencies><dependency><groupId>external</groupId><artifactId>math</artifactId></dependency></dependencies>",
                "<dependencies><dependency><scope>runtime</scope></dependency></dependencies>")) {
            Files.writeString(pom, "<project>" + body + "</project>");
            assertTrue(MavenLibraries.needsMaven(pom));
        }
    }

    @Test
    void pinsTheResolvedRuntimeGraphWithClassifiersInMavenOrder() throws IOException {
        Path first = Files.writeString(module.resolve("first library.jar"), "abc");
        Path second = Files.writeString(module.resolve("second.jar"), "second");
        var result = MavenLibraries.parse(List.of(HEADER,
                "   org.dnacontainer:dnacontainer-sdk:jar:0.2.0:compile:excluded",
                "   org.junit:junit:jar:2.0:test:excluded", "org.example:provided:jar:1:provided:excluded",
                "   org.example:extra:jar:linux-x86:3.1+4:runtime:" + second + " -- module org.example.extra",
                "   org.example:base:jar:1.0:compile:" + first + " -- module base (auto)", ""));
        assertEquals(2, result.size());
        assertEquals(new MavenLibraries.Library("org.example:base:1.0", 3,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", first), result.get(1));
        assertEquals("org.example:extra:3.1+4:linux-x86", result.get(0).coordinate());
        assertEquals(second, result.get(0).path());
        assertTrue(MavenLibraries.parse(List.of(HEADER, "   none", "")).isEmpty());
    }

    @Test
    void rejectsMalformedMissingDuplicateConflictingOrOversizedGraphs() throws IOException {
        Path jar = Files.writeString(module.resolve("lib.jar"), "abc");
        String row = "org.example:lib:jar:1:compile:" + jar;
        var many = new ArrayList<>(List.of(HEADER));
        for (int i = 0; i < 257; i++) many.add("org.example:lib" + i + ":jar:1:compile:" + jar);
        for (var lines : List.of(List.of(HEADER), List.of(row), List.of(HEADER, "invalid"), List.of(HEADER, "none", row),
                List.of(HEADER, row, row), List.of(HEADER, row, row.replace("jar:1:", "jar:2:")),
                List.of(HEADER, row.replace("org.example", "org..example")),
                List.of(HEADER, row.replace("jar:1:", "jar:[1,3):")),
                List.of(HEADER, row.replace("lib.jar", "missing.jar")), many)) {
            assertThrows(IllegalArgumentException.class, () -> MavenLibraries.parse(lines));
        }
        try (var file = new java.io.RandomAccessFile(jar.toFile(), "rw")) {
            file.setLength(50L * 1024 * 1024 + 1);
        }
        var error = assertThrows(IllegalArgumentException.class, () -> MavenLibraries.parse(List.of(HEADER, row)));
        assertTrue(error.getMessage().contains("50 MiB"));
    }
}
