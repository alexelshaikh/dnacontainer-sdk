package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ProjectWizardTest {
    @TempDir Path temp;

    @Test
    void allStartersCompileAndCarryTheSelectedIdentity() throws IOException {
        var categories = Map.of("ENCODER", Category.FILE_ENCODER, "ECC", Category.ERROR_CORRECTION,
                "OPTIMISATION", Category.OPTIMISATION, "CONSTRAINT", Category.CONSTRAINT);
        for (var item : categories.entrySet()) {
            String name = "Demo \"α\" $1 \\sample";
            Path folder = ProjectWizard.create("--category", item.getKey(), "--name", name,
                    "--directory", temp.resolve("New " + item.getKey()).toString(),
                    "--package", "org.example.test", "--class", "Custom", "--id", "org.example.custom",
                    "--version", "1.2.3", "--authors", "Zoë & Jo\\Smith", "--license", "Apache-2.0");
            Path root = folder.resolve("src/main/java");
            Path java = root.resolve("org/example/test/Custom.java");
            var descriptor = SourceBuild.run(java, root, List.of(), (plugin, build) -> {
                assertEquals(1, build.sources().size());
                assertEquals("org.example.test.Custom", plugin.getClass().getName());
                return plugin.descriptor();
            });
            assertEquals(item.getValue(), descriptor.category());
            assertEquals("org.example.custom", descriptor.id());
            assertEquals("1.2.3", descriptor.implementationVersion());
            assertEquals(name, descriptor.label());
            var metadata = new Properties();
            try (var reader = Files.newBufferedReader(folder.resolve("submission.properties"))) {
                metadata.load(reader);
            }
            assertEquals("Zoë & Jo\\Smith", metadata.getProperty("authors"));
            assertEquals("Apache-2.0", metadata.getProperty("license"));
            assertTrue(Files.isRegularFile(folder.resolve("src/test/java/org/example/test/CustomTest.java")));
            var pom = folder.resolve("pom.xml");
            assertFalse(MavenLibraries.needsMaven(pom));
            assertTrue(Files.readString(pom).contains("<version>" + AlgorithmPlugin.SDK_VERSION + "</version>"));
            String run = Files.readString(folder.resolve(".run/Export Custom.run.xml"));
            assertTrue(run.contains("src/main/java/org/example/test/Custom.java"));
            assertTrue(run.contains("module name=\"org.example.custom\""));
        }
    }

    @Test
    void starterInstructionsMatchTheClassModuleAndSdkWithoutCopyingAuthorDetails() throws IOException {
        for (var starter : ProjectTemplates.Starter.values()) {
            String type = starter.suggestedClass;
            Path folder = ProjectWizard.create("--category", starter.name(), "--directory",
                    temp.resolve("Project " + type).toString(), "--package", "org.example.demo",
                    "--authors", "Private Author");
            String guide = Files.readString(folder.resolve("README.md"));
            String main = "src/main/java/org/example/demo/" + type + ".java";
            String test = "src/test/java/org/example/demo/" + type + "Test.java";
            for (String file : List.of(main, test, "pom.xml", "LICENSE-example.txt", "NOTICE")) {
                assertTrue(Files.isRegularFile(folder.resolve(file)), file);
                assertTrue(guide.contains("](" + file + ")"), file);
            }
            assertTrue(Files.readString(folder.resolve("NOTICE")).contains("The Apache Software Foundation"));
            assertTrue(Files.readString(folder.resolve("LICENSE-example.txt")).contains("Apache License"));
            assertEquals(List.of("/mvnw text eol=lf", "/mvnw.cmd text eol=crlf"),
                    Files.readAllLines(folder.resolve(".gitattributes")));
            String action = "Export " + type;
            assertTrue(Files.isRegularFile(folder.resolve(".run/" + action + ".run.xml")));
            assertTrue(guide.contains("**" + action + "**"));
            assertTrue(guide.contains(starter.label));
            assertTrue(guide.contains(starter.example + ".java"));
            assertTrue(guide.contains("./mvnw test") && guide.contains(".\\mvnw.cmd test"));
            assertTrue(guide.contains("target/surefire-reports/TEST-org.example.demo." + type + "Test.xml"));
            assertTrue(guide.contains("java -jar \"$SDK/target/dnacontainer-sdk-"
                    + AlgorithmPlugin.SDK_VERSION + ".jar\" " + main));
            assertTrue(guide.contains("target/" + type + "/submission.json"));
            assertTrue(guide.contains("docs/index.html") && guide.contains("report.html"));
            assertTrue(guide.contains("Where submissions are enabled") && guide.contains("export again"));
            assertFalse(guide.contains("private pilot"));
            assertFalse(guide.contains("Private Author"));
            assertFalse(guide.contains(folder.toString()));
        }
    }

    @Test
    void minimalOptionsProduceAPrivatePreviewAndAWrapper() throws IOException {
        Path folder = ProjectWizard.create("--category", "ecc", "--directory", temp.resolve("ECC").toString());
        assertTrue(Files.isRegularFile(folder.resolve("src/main/java/org/example/MyCorrection.java")));
        assertTrue(Files.readString(folder.resolve("submission.properties")).contains("authors=\nlicense=\n"));
        assertTrue(Files.readString(folder.resolve(".gitignore")).contains("submission.properties"));
        assertTrue(Files.size(folder.resolve("LICENSE-example.txt")) > 1000);
        assertTrue(Files.size(folder.resolve("mvnw")) > 1000);
        assertTrue(Files.size(folder.resolve("mvnw.cmd")) > 1000);
        assertTrue(Files.readString(folder.resolve(".mvn/wrapper/maven-wrapper.properties")).contains("distributionUrl="));
        if (folder.getFileSystem().supportedFileAttributeViews().contains("posix"))
            assertTrue(Files.isExecutable(folder.resolve("mvnw")));
    }

    @Test
    void invalidInputAndExistingDestinationsStayUntouched() throws IOException {
        Path existing = Files.writeString(temp.resolve("pom.xml"), "user project");
        assertThrows(IllegalArgumentException.class, () -> ProjectWizard.create("--category", "ENCODER",
                "--directory", temp.toString()));
        assertEquals("user project", Files.readString(existing));
        var output = temp.resolve("uncreated");
        var invalid = Map.of("--class", "../../Other", "--package", "org.while", "--name", "a\nb",
                "--authors", "a\nlicense=MIT", "--id", "bad..id", "--version", "1.1",
                "--category", "ECC", "--unknown", "option");
        for (var entry : invalid.entrySet())
            assertThrows(IllegalArgumentException.class, () -> ProjectWizard.create("--category", "CONSTRAINT",
                    "--directory", output.toString(), entry.getKey(), entry.getValue()));
        assertFalse(Files.exists(output));
    }
}
