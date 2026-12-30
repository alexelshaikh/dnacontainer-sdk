package org.dnacontainer.sdk.testing;

import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Resolve the trusted author's Maven graph locally. No POM, repository URL or local path goes into a submission. */
final class MavenLibraries {
    private static final String GOAL = "org.apache.maven.plugins:maven-dependency-plugin:3.9.0:list";
    private static final int MAX_BYTES = 50 * 1024 * 1024;
    private static final int MAX_JARS = 256;
    private static final Pattern ROW = Pattern.compile(
            "([^:]+):([^:]+):([^:]+):(?:([^:]+):)?([^:]+):(compile|runtime|test|provided|system):(.+?)(?: -- module .*)?");
    private static final Pattern PART = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.+-]{0,127}");

    record Library(String coordinate, long bytes, String sha256, Path path) {}

    private MavenLibraries() {}

    static List<Library> resolve(Path module) throws IOException {
        if (module == null) return List.of();
        Path pom = module.resolve("pom.xml");
        if (Files.notExists(pom) || !needsMaven(pom)) return List.of();
        Path report = Files.createTempFile("dna-dependencies-", ".txt");
        try {
            runMaven(module.toAbsolutePath().normalize(), report);
            return parse(Files.readAllLines(report));
        } finally {
            Files.deleteIfExists(report);
        }
    }

    // Keep standalone SDK examples usable with just a JDK. Maven handles inheritance, profiles,
    // dependency management, substitutions and exclusions whenever the result is not obvious.
    static boolean needsMaven(Path pom) throws IOException {
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var project = factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
            if (!project.getTagName().equals("project") || child(project, "parent") != null ||
                    child(project, "profiles") != null) return true;
            var dependencies = child(project, "dependencies");
            if (dependencies == null) return false;
            for (var node = dependencies.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element dependency)) continue;
                if ("test".equals(text(dependency, "scope"))) continue;
                if (!"org.dnacontainer".equals(text(dependency, "groupId")) ||
                        !"dnacontainer-sdk".equals(text(dependency, "artifactId")) ||
                        child(dependency, "classifier") != null) return true;
            }
            return false;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IllegalArgumentException("Cannot read the module pom.xml.", e);
        }
    }

    private static Element child(Element parent, String name) {
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling())
            if (node instanceof Element element && element.getTagName().equals(name)) return element;
        return null;
    }

    private static String text(Element parent, String name) {
        var element = child(parent, name);
        return element == null ? "" : element.getTextContent().strip();
    }

    // Start the Maven distribution's own launcher with separate arguments, including on Windows.
    // This avoids passing module paths, temp paths or user input through cmd.exe or a POSIX shell.
    private static void runMaven(Path module, Path report) throws IOException {
        Path root = module;
        for (Path dir = module; dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve(".mvn"))) {
                root = dir;
                break;
            }
        }
        Path home = mavenHome(root);
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + System.getProperty("user.home"), "-Dmaven.home=" + home,
                "-Dmaven.multiModuleProjectDirectory=" + root, "-Dclassworlds.conf=" + home.resolve("bin/m2.conf"),
                "-cp", home.resolve("boot") + File.separator + "*", "org.codehaus.plexus.classworlds.launcher.Launcher",
                "-B", "-N", "-q", GOAL, "-DincludeScope=runtime", "-DoutputAbsoluteArtifactFilename=true",
                "-DoutputEncoding=UTF-8", "-DoutputFile=" + report));
        String repository = System.getProperty("maven.repo.local");
        if (repository != null) command.add("-Dmaven.repo.local=" + Path.of(repository).toAbsolutePath());
        if (Boolean.getBoolean("maven.offline")) command.add("-o");
        var process = new ProcessBuilder(command).directory(module.toFile())
                .redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(3, TimeUnit.MINUTES))
                throw new IOException("Maven dependency resolution timed out. Check your repository settings.");
            if (process.exitValue() != 0)
                throw new IllegalArgumentException("Maven could not resolve the module. Install the SDK locally and "
                        + "check mvn " + GOAL + " -DincludeScope=runtime in the module.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Maven dependency resolution was interrupted.", interrupted);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    // The Apache 3.4 only-script wrapper keys its extracted distribution by the URL's Java hash.
    // Prefer that exact installation over an unrelated version elsewhere on the author's machine.
    static Path wrapperHome(Path root, Path cache, String mirror) throws IOException {
        Path properties = root.resolve(".mvn/wrapper/maven-wrapper.properties");
        if (!Files.isRegularFile(properties)) return null;
        var settings = new Properties();
        try (var input = Files.newInputStream(properties)) {
            settings.load(input);
        }
        String url = settings.getProperty("distributionUrl", "").strip();
        String archive = url.substring(url.lastIndexOf('/') + 1);
        if (!archive.matches("apache-maven-3\\.[0-9]+\\.[0-9]+-bin\\.zip")) return null;
        int group = url.indexOf("/org/apache/maven/");
        if (group > 0 && mirror != null && !mirror.isBlank()) url = mirror + url.substring(group);
        Path home = cache.resolve(archive.substring(0, archive.length() - "-bin.zip".length()))
                .resolve(Integer.toHexString(url.hashCode()));
        return Files.isRegularFile(home.resolve("bin/m2.conf")) ? home : null;
    }

    private static Path mavenHome(Path root) throws IOException {
        String configured = System.getenv("MAVEN_USER_HOME");
        Path m2 = configured == null || configured.isBlank() ? Path.of(System.getProperty("user.home"), ".m2")
                : Path.of(configured).toAbsolutePath();
        Path cache = m2.resolve("wrapper/dists");
        Path wrapper = wrapperHome(root, cache, System.getenv("MVNW_REPOURL"));
        if (wrapper != null) return wrapper;
        for (String value : new String[]{System.getProperty("maven.home"), System.getenv("MAVEN_HOME"), System.getenv("M2_HOME")}) {
            if (value != null && !value.isBlank() && Files.isRegularFile(Path.of(value, "bin/m2.conf")))
                return Path.of(value).toAbsolutePath();
        }
        String path = System.getenv("PATH");
        if (path != null) for (String dir : path.split(File.pathSeparator)) {
            if (dir.isBlank()) continue;
            Path executable;
            try {
                executable = Path.of(dir, File.separatorChar == '\\' ? "mvn.cmd" : "mvn");
            } catch (InvalidPathException invalidEntry) {
                continue;
            }
            if (!executable.isAbsolute() || !Files.isRegularFile(executable)) continue;
            Path home = executable.toRealPath().getParent().getParent();
            if (home != null && Files.isRegularFile(home.resolve("bin/m2.conf"))) return home;
            if (home != null && Files.isRegularFile(home.resolve("libexec/bin/m2.conf"))) return home.resolve("libexec");
        }
        // IntelliJ can install Maven into the standard wrapper cache without changing PATH.
        if (Files.isDirectory(cache)) {
            try (var paths = Files.find(cache, 5, (file, attrs) -> attrs.isRegularFile() && file.endsWith("bin/m2.conf"))) {
                var latest = paths.filter(file -> cache.relativize(file).getName(0).toString()
                                .matches("apache-maven-3\\.(0|[1-9][0-9]?)\\.(0|[1-9][0-9]?)(-bin)?"))
                        .max(Comparator.comparing(file -> Runtime.Version.parse(cache.relativize(file).getName(0)
                                .toString().replace("apache-maven-", "").replace("-bin", "").replaceFirst("(\\.0)+$", ""))));
                if (latest.isPresent()) return latest.get().getParent().getParent();
            }
        }
        throw new IllegalArgumentException("Run the SDK's mvnw.cmd install (Windows) or ./mvnw install (macOS/Linux) "
                + "first, or set MAVEN_HOME to a Maven installation.");
    }

    static List<Library> parse(List<String> report) throws IOException {
        var result = new ArrayList<Library>();
        var keys = new HashSet<String>();
        long remaining = MAX_BYTES;
        boolean header = false, resolved = false, none = false;
        for (var raw : report) {
            String line = raw.strip();
            if (line.isEmpty()) continue;
            if (!header && line.equals("The following files have been resolved:")) {
                header = true;
                continue;
            }
            if (header && line.equals("none") && !resolved && !none) {
                none = true;
                continue;
            }
            var row = ROW.matcher(line);
            if (!header || none || !row.matches())
                throw new IllegalArgumentException("Unexpected Maven dependency report. Check " + GOAL + ".");
            resolved = true;
            if (!(row.group(6).equals("compile") || row.group(6).equals("runtime")) || row.group(3).equals("pom"))
                continue;
            String ga = part(row.group(1)) + ":" + part(row.group(2));
            String classifier = row.group(4) == null ? "" : ":" + part(row.group(4));
            if (ga.equals("org.dnacontainer:dnacontainer-sdk") && classifier.isEmpty()) continue;
            String coordinate = ga + ":" + part(row.group(5)) + classifier;
            if (!keys.add(ga + classifier))
                throw new IllegalArgumentException("Duplicate or conflicting Maven dependency " + ga + classifier + ".");
            if (result.size() >= MAX_JARS) throw new IllegalArgumentException("Use at most 256 runtime libraries.");
            Path jar = Path.of(row.group(7));
            if (!jar.isAbsolute() || !jar.toString().endsWith(".jar") || !Files.isRegularFile(jar))
                throw new IllegalArgumentException("Maven must resolve " + coordinate + " to a local JAR file.");
            long size = Files.size(jar);
            if (size == 0 || size > remaining)
                throw new IllegalArgumentException("Use non-empty Maven libraries totalling at most 50 MiB.");
            remaining -= size;
            result.add(new Library(coordinate, size, digest(jar, size), jar));
        }
        if (!resolved && !none) throw new IllegalArgumentException("Missing Maven dependency report. Check " + GOAL + ".");
        // The build, published pins and isolated reviewer must agree on classpath precedence.
        return List.copyOf(result);
    }

    private static String part(String value) {
        if (!PART.matcher(value).matches() || value.contains("..") || value.endsWith("."))
            throw new IllegalArgumentException("Use simple Maven coordinates with exact versions.");
        return value;
    }

    private static String digest(Path jar, long expected) throws IOException {
        try (var input = Files.newInputStream(jar)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[16384];
            long size = 0;
            for (int read; (read = input.read(buffer)) != -1; ) {
                size += read;
                if (size > expected) break;
                digest.update(buffer, 0, read);
            }
            if (size != expected) throw new IOException("A dependency changed during export. Retry the export.");
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
