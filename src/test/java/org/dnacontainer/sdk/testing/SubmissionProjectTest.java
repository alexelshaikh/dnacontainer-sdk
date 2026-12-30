package org.dnacontainer.sdk.testing;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class SubmissionProjectTest {
    private static final String MAIN = "demo.Start";
    private static final String FILE = "demo/Start.java";
    private static final String JAVA = "package demo;\n// file demo/Other.java 99\nclass Start {} // \uD83C\uDF0D\n";
    private static final String SHA = "f".repeat(64);
    private static final SubmissionProject.Library JAR =
            new SubmissionProject.Library("org.example:math:1.0:java17", 450, SHA);

    @Test
    void keepsSingleSourceDigestAndUsesDeterministicFramingForProjects() {
        var single = new SubmissionProject(MAIN, Map.of(FILE, JAVA), List.of());
        assertEquals(JAVA, single.encode());
        assertEquals(single.sources(), SubmissionProject.parse(JAVA, MAIN).sources());
        var another = new SubmissionProject.Library("com.example:utils:2.1", 50, SHA);
        var project = new SubmissionProject(MAIN, Map.of(FILE, JAVA, "demo/lib/Calc.java", "class Calc {}"),
                List.of(JAR, another));
        String text = project.encode();
        var parsed = SubmissionProject.parse(text, null);
        assertEquals(MAIN, parsed.main());
        assertEquals(project.sources(), parsed.sources());
        assertEquals(JAVA.getBytes(UTF_8).length + 13, parsed.sourceBytes());
        assertEquals(500, parsed.libraryBytes());
        assertEquals(List.of(JAR, another), parsed.libraries());
        assertEquals("org/example/math/1.0/math-1.0-java17.jar", JAR.repositoryPath());
        assertEquals("com/example/utils/2.1/utils-2.1.jar", another.repositoryPath());
        assertEquals(text, parsed.encode());
    }

    @Test
    void rejectsTruncationUnboundEntriesDuplicatePathsAndInvalidPins() {
        String project = new SubmissionProject(MAIN, Map.of(FILE, JAVA), List.of(JAR)).encode();
        String file = project.substring(project.indexOf("// file " + FILE));
        for (String invalid : List.of(project.stripTrailing(), project + file, project + file.replace(FILE, "demo/start.java"),
                project.replace(FILE, "../Start.java"), project.replace("org.example", "org..example"),
                project.replace("450 ", "050 "), project.replace(SHA, "abc"), project + "extra",
                project.replace("450 ", "52428801 "), project.replace(FILE + " " + JAVA.length(), FILE + " 1"))) {
            assertThrows(IllegalArgumentException.class, () -> SubmissionProject.parse(invalid, MAIN));
        }
        assertThrows(IllegalArgumentException.class, () -> SubmissionProject.parse(project, "demo.Other"));
        assertThrows(IllegalArgumentException.class, () -> new SubmissionProject(MAIN, Map.of(FILE, JAVA), List.of(JAR, JAR)));
    }

    @Test
    void budgetsUseUtf8BytesAndCombinedLibrarySizes() {
        String full = "ä".repeat(256 * 1024);
        var large = new SubmissionProject.Library("org.example:math:1.0", 50L << 20, SHA);
        var project = new SubmissionProject(MAIN, Map.of(FILE, full), List.of(large));
        assertEquals(512 * 1024, SubmissionProject.parse(project.encode(), MAIN).sourceBytes());
        assertThrows(IllegalArgumentException.class, () -> new SubmissionProject(MAIN, Map.of(FILE, full + "x"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new SubmissionProject(MAIN, Map.of(FILE, JAVA), List.of(large, JAR)));
    }
}
