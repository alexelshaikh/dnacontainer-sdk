package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Reuse the tested sample implementations as editable starter projects. */
final class ProjectTemplates {
    private ProjectTemplates() {}

    enum Starter {
        ENCODER("File encoding", "ByteFrames", "MyEncoder", """
                var codec = plugin.open(Map.of(), 8, () -> 1);
                for (byte[] bytes : vectors(2)) roundTrip(codec, 8, bytes);
                sizing(plugin, Map.of(), 8, 4096);
                """),
        ECC("Error correction", "TripleCopy", "MyCorrection", """
                var codec = plugin.codec(6, Map.of());
                reversible(codec, "AC", 6);
                assertEquals("AC", codec.decode("ATACCG"));
                """),
        OPTIMISATION("DNA optimisation", "SwapPairs", "MyOptimisation", """
                var codec = plugin.codec(Map.of());
                for (var input : java.util.List.of("", "A", "AC", "ACG", "ACGT"))
                    reversible(codec, input, input.length() + plugin.overhead(Map.of()));
                """),
        CONSTRAINT("DNA constraint", "LengthLimit", "MyConstraint", """
                var settings = plugin.descriptor().resolve(Map.of("limit", "3"));
                flags(plugin, settings, "ACG", 0);
                flags(plugin, settings, "ACGT", 1);
                """);

        final String label, example, suggestedClass, check;

        Starter(String label, String example, String suggestedClass, String check) {
            this.label = label;
            this.example = example;
            this.suggestedClass = suggestedClass;
            this.check = check;
        }

        @Override public String toString() { return label; }
    }

    private static final Pattern DESCRIPTOR = Pattern.compile(
            "new Descriptor\\(\"[^\"]*\", \"[^\"]*\",(\\s*Category\\.[A-Z_]+, 1, )\"[^\"]*\"");

    static Path create(Path destination, Starter starter, String name, String id, String pkg, String type,
                       String version, String authors, String license) throws IOException {
        var target = destination.toAbsolutePath().normalize();
        if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS) || target.getParent() == null)
            throw new IllegalArgumentException("Choose a new project directory. The selected path already exists.");
        String example = starter.example + ".java";
        String code = new String(resource("examples/" + example), UTF_8).replace("\r\n", "\n")
                .replace("package org.example;", "package " + pkg + ";")
                .replace("public final class " + starter.example + " ", "public final class " + type + " ");
        var descriptor = DESCRIPTOR.matcher(code);
        if (!descriptor.find()) throw new IOException("Cannot read the sample descriptor in " + example);
        String source = "// Adapted from the DNAContainer SDK example " + example + " (Apache-2.0).\n"
                + code.substring(0, descriptor.start()) + "new Descriptor(\"" + id + "\", "
                + SubmissionExport.quote(name) + "," + descriptor.group(1) + "\"" + version + "\""
                + code.substring(descriptor.end());

        // Stage beside the requested destination so failures never expose a half-written project.
        Path stage = Files.createTempDirectory(Files.createDirectories(target.getParent()), ".dna-project-");
        try {
            String path = pkg.replace('.', '/') + "/" + type;
            String main = "src/main/java/" + path + ".java";
            String test = "src/test/java/" + path + "Test.java";
            write(stage, main, source);
            write(stage, test, TEST.formatted(pkg, type, type, starter.check.indent(8)));
            write(stage, "pom.xml", POM.formatted(pkg, id, version, AlgorithmPlugin.SDK_VERSION));
            write(stage, "submission.properties", "# Complete both fields before submitting for review.\n"
                    + "authors=" + authors.replace("\\", "\\\\") + "\nlicense=" + license.replace("\\", "\\\\") + "\n");
            write(stage, ".run/Export " + type + ".run.xml", EXPORT.formatted(type, id, main));
            write(stage, ".gitignore", "target/\n.idea/\n*.iml\nsubmission.properties\n");
            write(stage, ".gitattributes", "/mvnw text eol=lf\n/mvnw.cmd text eol=crlf\n");
            write(stage, "README.md", README.formatted(type, main, test, pkg, starter.label, example,
                    AlgorithmPlugin.SDK_VERSION));
            Files.write(stage.resolve("LICENSE-example.txt"), resource("LICENSE"), CREATE_NEW);
            for (String file : new String[]{"NOTICE", "mvnw", "mvnw.cmd", ".mvn/wrapper/maven-wrapper.properties"}) {
                var output = stage.resolve(file);
                Files.createDirectories(output.getParent());
                Files.write(output, resource(file), CREATE_NEW);
            }
            if (stage.getFileSystem().supportedFileAttributeViews().contains("posix"))
                Files.setPosixFilePermissions(stage.resolve("mvnw"), PosixFilePermissions.fromString("rwxr-xr-x"));
            return Files.move(stage, target);
        } catch (IOException | RuntimeException failure) {
            try (var files = Files.walk(stage)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static void write(Path root, String file, String text) throws IOException {
        Path output = root.resolve(file);
        Files.createDirectories(output.getParent());
        Files.writeString(output, text, CREATE_NEW);
    }

    private static byte[] resource(String name) throws IOException {
        // A dependency can supply its own META-INF/LICENSE or NOTICE. Use the SDK starter copies.
        try (var input = ProjectTemplates.class.getResourceAsStream("/starter/" + name)) {
            if (input != null) return input.readAllBytes();
        }
        // IntelliJ may compile directly without running Maven's copy-resources execution.
        if (ProjectTemplates.class.getResource("ProjectTemplates.class").getProtocol().equals("file")) {
            String relative = name.replace("examples/", "example/src/main/java/org/example/");
            for (Path sdk : new Path[]{Path.of(""), Path.of("dnacontainer-sdk")}) {
                if (Files.isRegularFile(sdk.resolve("src/main/java/org/dnacontainer/sdk/testing/ProjectWizard.java")))
                    return Files.readAllBytes(sdk.resolve(relative));
            }
        }
        throw new IOException("Missing SDK starter resource " + name + ". Rebuild the SDK with Maven.");
    }

    private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>%s</groupId>
                <artifactId>%s</artifactId>
                <version>%s</version>
                <properties>
                    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                    <maven.compiler.release>17</maven.compiler.release>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.dnacontainer</groupId>
                        <artifactId>dnacontainer-sdk</artifactId>
                        <version>%s</version>
                    </dependency>
                    <dependency>
                        <groupId>org.junit.jupiter</groupId>
                        <artifactId>junit-jupiter</artifactId>
                        <version>6.2.0-M1</version>
                        <scope>test</scope>
                    </dependency>
                </dependencies>
                <build>
                    <plugins>
                        <plugin>
                            <groupId>org.apache.maven.plugins</groupId>
                            <artifactId>maven-compiler-plugin</artifactId>
                            <version>3.16.0</version>
                        </plugin>
                        <plugin>
                            <groupId>org.apache.maven.plugins</groupId>
                            <artifactId>maven-surefire-plugin</artifactId>
                            <version>3.6.1</version>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

    private static final String TEST = """
            package %s;

            import org.junit.jupiter.api.Test;

            import java.util.Map;

            import static org.dnacontainer.sdk.testing.ContractChecks.*;
            import static org.junit.jupiter.api.Assertions.*;

            class %sTest {
                @Test
                void exampleContract() {
                    var plugin = new %s();
            %s    }
            }
            """;

    private static final String EXPORT = """
            <component name="ProjectRunConfigurationManager">
              <configuration default="false" name="Export %s" type="Application" factoryName="Application">
                <option name="MAIN_CLASS_NAME" value="org.dnacontainer.sdk.testing.SubmissionExport" />
                <module name="%s" />
                <option name="PROGRAM_PARAMETERS" value="%s" />
                <option name="WORKING_DIRECTORY" value="$PROJECT_DIR$" />
                <method v="2">
                  <option name="Make" enabled="true" />
                </method>
              </configuration>
            </component>
            """;

    private static final String README = """
            # %1$s

            %5$s starter for DNAContainer SDK %7$s. Open `docs/index.html` in the **SDK folder** for the offline developer guide.

            ## Start here

            1. Use a full JDK 17 or newer. In the **SDK folder**, run `./mvnw install` once
               (Windows PowerShell `.\\mvnw.cmd install`). This installs SDK %7$s locally.
            2. Open [pom.xml](pom.xml) in IntelliJ IDEA as a Maven project. This README is in your **project folder**.
            3. Edit [%1$s.java](%2$s). The `Descriptor` sets the algorithm ID, display name and version.
               Add your own expected results and edge cases in [%1$sTest.java](%3$s).
            4. Enter the implementation authors and applicable license in `submission.properties` beside `pom.xml`.
               Leave either field blank for a private preview. Both values will appear in the export if supplied.

            ## Test your changes

            Run **%1$sTest** in IntelliJ or run the Maven command in the **project folder**.

            | Windows PowerShell | macOS or Linux |
            | --- | --- |
            | `.\\mvnw.cmd test` | `./mvnw test` |

            Maven runs your JUnit tests. Check `target/surefire-reports/TEST-%4$s.%1$sTest.xml` for the results.
            The test command does not create a submission file.

            ## Export one file

            Run **Export %1$s** in IntelliJ. For a terminal export, save the path to the SDK first.

            1. In the **SDK folder**, run `$SDK = (Get-Location).Path` in Windows PowerShell or
               `SDK="$PWD"` on macOS or Linux.
            2. In the same terminal, change to your **project folder** and run the following command.

            ```sh
            java -jar "$SDK/target/dnacontainer-sdk-%7$s.jar" %2$s
            ```

            The exporter compiles your current source and runs the SDK checks and benchmarks. Run your JUnit
            tests separately. Export executes code and dependencies locally, so use only trusted projects.

            After a successful export, open `report.html` in the **SDK folder** and select
            **`target/%1$s/submission.json`** from the **project folder**. Review the results, then inspect the
            sources and metadata in the JSON before sharing. Nothing is uploaded automatically.
            Where submissions are enabled, use synthetic examples and submit only the exported JSON.
            Make changes in your project and export again. The portal displays the exported fields as read-only.

            ## Troubleshooting

            | Symptom | What to check |
            | --- | --- |
            | SDK dependency or JAR missing | Install SDK %7$s from its own folder and reload this project's Maven dependencies. |
            | Java file outside the module source root | Open this project's `pom.xml` as a Maven project. Reload Maven and check that your code is under `src/main/java`. |
            | Export failed but a JSON file exists | The previous export stays in place. Fix the first reported problem, export again and use the path printed on success. |
            | Preview only | Fill in `authors` and `license` in `submission.properties`, then export again. |
            | ID already in use | Choose a unique ID for your own algorithm. Keep the ID and version for a requested revision. Use a new version for an update to your released algorithm. |

            Make corrections in this project and export again. Editing the JSON can invalidate the test matrix.

            The starter implementation adapts the DNAContainer SDK example `%6$s` under
            [Apache-2.0](LICENSE-example.txt). The included Maven Wrapper uses the same license.
            Keep the wrapper [attribution](NOTICE) and the notices for code you reuse.
            """;
}
