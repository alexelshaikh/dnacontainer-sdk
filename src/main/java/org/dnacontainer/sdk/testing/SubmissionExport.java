package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.Parameter;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Builds and runs the author's trusted Java source locally. Never use on third-party submissions.
 * For Maven sources under {@code src/main/java}, an optional UTF-8 {@code submission.properties}
 * next to the module's {@code pom.xml} supplies defaults for {@link #notes(Map)}.
 * Explicit options take precedence. Missing authors or license produce a private preview.
 */
public final class SubmissionExport {
    private static final Set<String> NOTES = Set.of("authors", "description", "institution", "methodReference",
            "doi", "projectUrl", "license", "limitations", "costModel", "examples", "dependencies", "buildInstructions");
    private static final int MAX_PROPERTIES = 64 * 1024;
    private static final int MAX_JSON = 1024 * 1024;
    private static final String SCHEMA = "dna-submission-v3";
    private static final String VERSION = "DNAContainer SDK " + AlgorithmPlugin.SDK_VERSION + " (" + SCHEMA + ")";

    private final Path source;
    private final Map<String, String> notes = new TreeMap<>();
    private int width = 192;
    private int maxParallelism = 8;
    private String cpu = "";

    private SubmissionExport(Path source) {
        this.source = source.toAbsolutePath().normalize();
    }

    /**
     * Choose the trusted entry class. The compiler discovers referenced Java files under src/main/java.
     * @param source UTF-8 file declaring a public plugin in a named package
     * @return an export request that runs only when exported
     */
    public static SubmissionExport from(Path source) {
        return new SubmissionExport(source);
    }

    /**
     * Find a Maven source next to the compiled module or under the current working directory.
     * @param type plugin class whose current source should be compiled and tested
     * @return an export request for the matching Java file
     * @throws IllegalArgumentException if the corresponding Maven source cannot be found
     */
    public static SubmissionExport from(Class<? extends AlgorithmPlugin> type) {
        String relative = "src/main/java/" + type.getName().replace('.', '/') + ".java";
        var location = type.getProtectionDomain().getCodeSource();
        if (location != null && "file".equals(location.getLocation().getProtocol())) {
            try {
                var classes = Path.of(location.getLocation().toURI());
                if (classes.getParent() != null && classes.getParent().getParent() != null) {
                    Path file = classes.getParent().getParent().resolve(relative);
                    if (Files.isRegularFile(file)) return from(file);
                }
            } catch (java.net.URISyntaxException ignored) {
                // Look in the author's working directory below.
            }
        }
        for (String root : new String[]{"", "example", "dnacontainer-sdk/example"}) {
            Path file = Path.of(root).resolve(relative);
            if (Files.isRegularFile(file)) return from(file);
        }
        throw new IllegalArgumentException("Cannot find " + relative + ". Use SubmissionExport.from(Path) instead.");
    }

    /**
     * Add the implementation credits to the exported submission.
     * @param authors one line of attribution, up to 200 characters
     * @return this request
     */
    public SubmissionExport authors(String authors) { return notes(Map.of("authors", authors)); }

    /**
     * Record the license chosen by the author. No permissions are inferred.
     * @param license applicable license name or SPDX identifier
     * @return this request
     */
    public SubmissionExport license(String license) { return notes(Map.of("license", license)); }

    /**
     * Supply authors, license or optional notes such as description, limitations, costModel or examples.
     * A blank value clears a previous override, including a value from the module's properties file.
     * @param values form field names and values
     * @return this request
     * @throws IllegalArgumentException for unsupported names or invalid values
     */
    public SubmissionExport notes(Map<String, String> values) {
        validateNotes(values);
        values.forEach((key, value) -> notes.put(key, value.strip()));
        return this;
    }

    private static void validateNotes(Map<String, String> values) {
        if (!NOTES.containsAll(values.keySet()))
            throw new IllegalArgumentException("Only submission notes can be supplied manually.");
        values.forEach(SubmissionExport::validate);
    }

    private static Map<String, String> localNotes(Path file) throws IOException {
        var defaults = new TreeMap<String, String>();
        if (file == null || Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return defaults;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Use a regular file for submission.properties.");
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_PROPERTIES + 1);
            if (bytes.length > MAX_PROPERTIES)
                throw new IllegalArgumentException("Keep submission.properties within 64 KiB.");
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            var properties = new Properties();
            properties.load(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
            for (String key : properties.stringPropertyNames()) defaults.put(key, properties.getProperty(key));
            validateNotes(defaults);
            defaults.replaceAll((key, value) -> value.strip());
            return defaults;
        } catch (java.nio.charset.CharacterCodingException invalid) {
            throw new IllegalArgumentException("Save submission.properties as UTF-8.", invalid);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Invalid submission.properties. " + invalid.getMessage(), invalid);
        }
    }

    /**
     * Label the benchmark processor without collecting a machine or user identifier.
     * The SDK always records the architecture and processor count reported by the JVM.
     * @param model optional CPU model, at most 120 characters, without private host details
     * @return this request
     * @throws IllegalArgumentException if the label is not a single line or is too long
     */
    public SubmissionExport cpu(String model) {
        validate("cpu", model);
        if (model.codePoints().anyMatch(c -> c >= 0x202a && c <= 0x202e || c >= 0x2066 && c <= 0x2069))
            throw new IllegalArgumentException("Invalid directional control in CPU model.");
        cpu = model.strip();
        return this;
    }

    /**
     * Select a benchmark width. The SDK also tests ordered encoders at fixed frame widths.
     * @param bases multiple of four from 8 through 4096, default 192
     * @return this request
     * @throws IllegalArgumentException if the requested width is outside this range or not divisible by four
     */
    public SubmissionExport width(int bases) {
        if (bases < 8 || bases > 4096 || bases % 4 != 0)
            throw new IllegalArgumentException("Use a multiple of four from 8 to 4096 bases.");
        width = bases;
        return this;
    }

    /**
     * Limit local scaling measurements to 1, 2, 4 and 8 CPUs up to the smaller of this limit and
     * the available processor count. The mandatory compatibility check always compares 1 and 2.
     * @param cpus maximum CPU budget for timing, from 1 through 8 (default 8)
     * @return this request
     * @throws IllegalArgumentException if the limit is outside the supported range
     */
    public SubmissionExport maxParallelism(int cpus) {
        if (cpus < 1 || cpus > 8) throw new IllegalArgumentException("Use --max-parallelism from 1 to 8.");
        maxParallelism = cpus;
        return this;
    }

    /**
     * Compile and check the trusted source, then write the private draft.
     * @return the absolute path under the source module's target directory, or the current directory's target
     * @throws IOException if a file cannot be read or written
     * @throws IllegalArgumentException if compilation, validation or a mandatory check fails
     */
    public Path export() throws IOException {
        return export(defaultOutput());
    }

    private Path defaultOutput() {
        Path root = sourceModule();
        if (root == null) root = Path.of("");
        String name = source.getFileName().toString().replaceFirst("[.]java$", "");
        return root.resolve("target").resolve(name).resolve("submission.json");
    }

    private Path sourceModule() {
        for (Path dir = source.getParent(); dir != null; dir = dir.getParent()) {
            if (dir.endsWith(Path.of("src", "main", "java"))) return dir.resolve("../../..").normalize();
        }
        return null;
    }

    /**
     * Run all checks before replacing a draft. A failed check leaves any previous export in place.
     * @param file destination ending in .json
     * @return the absolute path to the completed export
     * @throws IOException if a file cannot be read or written
     * @throws IllegalArgumentException if compilation, validation or a mandatory check fails
     */
    public Path export(Path file) throws IOException {
        return withStaleWarning(file, () -> build(file, null, null));
    }

    @FunctionalInterface
    private interface BuildAction {
        Path run() throws IOException;
    }

    private static Path withStaleWarning(Path file, BuildAction action) throws IOException {
        try {
            return action.run();
        } catch (IOException | RuntimeException | AssertionError | LinkageError failure) {
            String warning = ExportDiagnostics.staleWarning(file);
            if (!warning.isEmpty()) System.err.println(warning);
            throw failure;
        }
    }

    /**
     * Include an additional passing Surefire suite. The SDK always compiles and checks the supplied source.
     * @param file destination ending in .json
     * @param descriptor expected metadata from the same source
     * @param source trusted Java source to execute locally
     * @param report one complete Surefire XML suite
     * @param notes optional attribution and form fields
     * @throws IOException if a file cannot be read or written
     * @throws IllegalArgumentException if validation, compilation, tests or report verification fails
     */
    public static void write(Path file, Descriptor descriptor, Path source, Path report,
                             Map<String, String> notes) throws IOException {
        withStaleWarning(file, () -> from(source).notes(notes).build(file, descriptor, summary(report)));
    }

    private Path build(Path file, Descriptor expected, String junit) throws IOException {
        if (!file.getFileName().toString().endsWith(".json"))
            throw new IllegalArgumentException("Choose a JSON output file.");
        if (!source.getFileName().toString().endsWith(".java"))
            throw new IllegalArgumentException("Select the Java file declaring the plugin.");
        Path module = sourceModule();
        Path properties = module != null && Files.isRegularFile(module.resolve("pom.xml"))
                ? module.resolve("submission.properties") : null;
        var metadata = localNotes(properties);
        metadata.putAll(notes);
        metadata.values().removeIf(String::isBlank);
        ExportSafety.metadata(metadata);
        var jars = MavenLibraries.resolve(module);
        var libraries = jars.stream().map(jar ->
                new SubmissionProject.Library(jar.coordinate(), jar.bytes(), jar.sha256())).toList();
        Path root = module == null ? null : module.resolve("src/main/java");
        var result = SourceBuild.run(source, root, jars.stream().map(MavenLibraries.Library::path).toList(), (plugin, build) -> {
            if (!build.libraryHashes().equals(jars.stream().map(MavenLibraries.Library::sha256).toList()))
                throw new IllegalArgumentException("A dependency changed during export. Retry the export.");
            Descriptor descriptor = plugin.descriptor();
            String type = plugin.getClass().getName();
            if (type.length() > 160 || !type.matches("(?:[a-zA-Z_][a-zA-Z_0-9]*[.])+[a-zA-Z_][a-zA-Z_0-9]*"))
                throw new IllegalArgumentException("Use a named Java package and public class, e.g. org.example.ByteFrames.");
            if (expected != null && !expected.equals(descriptor))
                throw new IllegalArgumentException("The descriptor does not match the compiled source.");
            if (!Descriptor.validId(descriptor.id()) || !Descriptor.validVersion(descriptor.implementationVersion())
                    || descriptor.legacy() || !Set.of("classic", "native").containsAll(descriptor.backends()))
                throw new IllegalArgumentException("Use a community ID, release version and supported backends.");
            var project = new SubmissionProject(type, build.sources(), libraries);
            String snapshot = project.encode();
            validate("source", snapshot);
            var checks = ExportChecks.run(plugin, width);
            var rows = ExportBenchmark.measure(plugin, width);
            if (descriptor.category() == Category.FILE_ENCODER
                    && rows.stream().anyMatch(row -> row.fault().equals("Undetected")))
                throw new IllegalArgumentException("The file decoder returned incorrect data after a substitution.");
            var scaling = ExportScaling.measure(plugin, width, maxParallelism);
            if (!descriptor.equals(plugin.descriptor()))
                throw new IllegalArgumentException("The descriptor changed during the tests.");
            return new ExportReport(descriptor, source.getFileName().toString(), width, digest(snapshot), checks, rows,
                    scaling, BenchmarkEnvironment.current(cpu), project, build.classes(), build.compileMs());
        });
        var descriptor = result.descriptor();
        var fields = result.defaults();
        fields.putAll(metadata);
        fields.put("schema", SCHEMA);
        fields.put("sdkVersion", AlgorithmPlugin.SDK_VERSION);
        fields.put("algorithmId", descriptor.id());
        fields.put("name", descriptor.label());
        fields.put("version", descriptor.implementationVersion());
        fields.put("category", result.category());
        String parameters = descriptor.parameters().stream().map(SubmissionExport::parameter).collect(Collectors.joining("\n"));
        fields.put("parameters", parameters.length() <= 2000 ? parameters :
                descriptor.parameters().size() + " parameters. See the SDK test matrix for the complete definitions.");
        fields.put("source", result.project().encode());
        fields.put("sourceSha256", result.hash());
        fields.put("testReport", result.matrix() + (junit == null ? "" : "\n" + junit));
        String backends = descriptor.backends().stream().sorted().map(SubmissionExport::quote)
                .collect(Collectors.joining(",", "[", "]"));
        var json = new StringJoiner(",\n  ", "{\n  ", "\n}\n");
        json.add("\"backends\": " + backends);
        fields.forEach((key, value) -> {
            validate(key, value);
            json.add(quote(key) + ": " + quote(value));
        });
        byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_JSON) throw new IllegalArgumentException("The complete SDK export exceeds 1 MiB.");
        Path output = file.toAbsolutePath().normalize();
        Path parent = Files.createDirectories(output.getParent());
        Path pending = Files.createTempFile(parent, ".submission-", ".tmp");
        try {
            Files.write(pending, bytes);
            try {
                Files.move(pending, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(pending, output, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
        System.out.println(VERSION);
        result.printSummary();
        System.out.println("Export size: " + bytes.length + " / " + MAX_JSON + " bytes");
        String missing = java.util.stream.Stream.of("authors", "license")
                .filter(key -> !metadata.containsKey(key)).collect(Collectors.joining(" and "));
        if (missing.isEmpty()) {
            System.out.println("Private file ready for import: " + output);
        } else {
            System.out.println("Preview only. Missing " + missing + ". Source and test report saved to " + output);
            if (properties != null) System.out.println("Set " + missing + " in " + properties + " and export again.");
            System.out.println("You can also use --authors NAME and --license SPDX or the SDK authors() and license() methods.");
        }
        return output;
    }

    private static String parameter(Parameter parameter) {
        return parameter.name() + " (" + parameter.label() + "), " + parameter.type()
                + ", default " + parameter.defaultValue()
                + (parameter.minimum() == null ? "" : ", min " + parameter.minimum())
                + (parameter.maximum() == null ? "" : ", max " + parameter.maximum());
    }

    private static void validate(String key, String value) {
        ExportSafety.metadata(key, value);
        int max = switch (key) {
            case "source" -> SubmissionProject.MAX_BYTES;
            case "name" -> 80;
            case "authors", "doi" -> 200;
            case "institution" -> 150;
            case "methodReference" -> 500;
            case "projectUrl" -> 400;
            case "license" -> 100;
            case "cpu" -> 120;
            case "description" -> 3000;
            case "testReport" -> 64000;
            default -> 2000;
        };
        boolean multiline = max >= 2000;
        if (value.length() > max || value.codePoints().anyMatch(c -> Character.getType(c) == Character.SURROGATE
                || c == 0x2028 || c == 0x2029 || Character.isISOControl(c)
                && !(multiline && (c == '\n' || c == '\r' || c == '\t'))))
            throw new IllegalArgumentException("Invalid characters or excessive length in " + key + ".");
        if ("doi".equals(key) && !value.isBlank() && !value.strip().matches("10[.][0-9]{4,9}/\\S+"))
            throw new IllegalArgumentException("Enter a DOI such as 10.1234/example.");
        if ("projectUrl".equals(key) && !value.isBlank()) {
            var uri = URI.create(value.strip());
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null)
                throw new IllegalArgumentException("Enter an HTTPS project URL without credentials.");
        }
    }

    // All remaining control characters have been rejected by validate().
    static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    // Surefire properties, test names, stack traces and captured output can contain private machine data.
    private static String summary(Path report) throws IOException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (var input = Files.newInputStream(report)) {
            XMLStreamReader reader = factory.createXMLStreamReader(input);
            try {
                if (reader.nextTag() != XMLStreamConstants.START_ELEMENT || !reader.getLocalName().equals("testsuite"))
                    throw new IllegalArgumentException("Choose one Surefire TEST-*.xml report.");
                int tests = count(reader, "tests");
                int failures = count(reader, "failures");
                int errors = count(reader, "errors");
                int skipped = count(reader, "skipped");
                if (tests == 0 || failures != 0 || errors != 0 || skipped != 0)
                    throw new IllegalArgumentException("The supplied JUnit suite must run at least one test and pass every test.");
                // A truncated report or a stale header must not count tests that were never recorded.
                int depth = 1, cases = 0;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        depth++;
                        String name = reader.getLocalName();
                        if (name.equals("testcase") && depth == 2) cases++;
                        if (Set.of("failure", "error", "skipped", "testsuite").contains(name))
                            throw new IllegalArgumentException("Choose a single passing suite without skipped tests.");
                    } else if (event == XMLStreamConstants.END_ELEMENT) depth--;
                }
                if (cases != tests) throw new IllegalArgumentException("The test count differs from the recorded cases.");
                return "JUnit suite · tests " + tests + ", failures " + failures + ", errors " + errors
                        + ", skipped " + skipped + ".";
            } finally {
                reader.close();
            }
        } catch (XMLStreamException invalid) {
            throw new IllegalArgumentException("Choose a valid Surefire TEST-*.xml report.", invalid);
        }
    }

    private static int count(XMLStreamReader reader, String name) {
        String value = reader.getAttributeValue(null, name);
        if (value == null || !value.matches("[0-9]{1,9}"))
            throw new IllegalArgumentException("Missing or invalid test count for " + name + ".");
        return Integer.parseInt(value);
    }

    /**
     * Run the SDK JAR with a trusted entry source, either standalone or inside a Maven project.
     * @param args Java file followed by optional flag and value pairs, {@code --help} or {@code --version}
     */
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("init")) {
            ProjectWizard.main(java.util.Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        if (args.length == 1 && args[0].equals("--version")) {
            System.out.println(VERSION);
            return;
        }
        if (args.length == 0 || args[0].equals("--help")) {
            System.out.println(VERSION + "\nCheck the SDK and export format with java -jar sdk.jar --version.\n"
                    + "Create a project with java -jar sdk.jar init (use init --help for CLI options).\n"
                    + "Export with java -jar sdk.jar MyPlugin.java [--authors NAME] [--license SPDX] "
                    + "[--cpu MODEL] [--width 192] [--max-parallelism 8] [--output submission.json]\n"
                    + "Scale up to 1, 2, 4 or 8 available CPUs. The compatibility check always tests 1 and 2.\n"
                    + "Set authors and license here or in UTF-8 submission.properties beside the module pom.xml.\n"
                    + "Without both fields the SDK writes a preview only.\n"
                    + "Only use your own trusted source. Tests run on this computer with your permissions.");
            return;
        }
        if (exportCommand(args) != 0) System.exit(1);
    }

    static int exportCommand(String[] args) {
        Path output = null;
        try {
            // Resolve the destination before validating earlier options so warnings refer to the correct file.
            for (int i = 1; i + 1 < args.length; i += 2)
                if (args[i].equals("--output")) output = Path.of(args[i + 1]);
            var request = from(Path.of(args[0]));
            if (output == null) output = request.defaultOutput();
            for (int i = 1; i < args.length; i += 2) {
                if (!args[i].startsWith("--") || i + 1 == args.length)
                    throw new IllegalArgumentException("Expected --option value. Use --help for examples.");
                if (args[i].equals("--output")) continue;
                String value = args[i + 1];
                switch (args[i]) {
                    case "--width" -> request.width(Integer.parseInt(value));
                    case "--max-parallelism" -> {
                        if (!value.matches("[1-8]"))
                            throw new IllegalArgumentException("Use --max-parallelism from 1 to 8.");
                        request.maxParallelism(Integer.parseInt(value));
                    }
                    case "--cpu" -> request.cpu(value);
                    default -> request.notes(Map.of(args[i].substring(2), value));
                }
            }
            request.build(output, null, null);
            return 0;
        } catch (IOException | RuntimeException | AssertionError | LinkageError failure) {
            System.err.println(ExportDiagnostics.message(failure, output));
            return 1;
        }
    }
}
