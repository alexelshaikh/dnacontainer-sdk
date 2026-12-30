package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.AlgorithmPlugin;

import javax.lang.model.SourceVersion;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.jar.Attributes;
import java.util.jar.JarFile;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Compiles and executes the author's trusted source in the current JVM. */
final class SourceBuild {
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_FILES = 64;

    private SourceBuild() {}

    record Build(Map<String, String> sources, int classes, long compileMs, List<String> libraryHashes) {}

    static <T> T run(String fileName, String source, Function<AlgorithmPlugin, T> action) throws IOException {
        var project = new Sources(null);
        ExportSafety.source(fileName, source);
        project.text.put(fileName, source);
        return run(project, fileName, List.of(), (plugin, build) -> action.apply(plugin));
    }

    static <T> T run(Path source, Path sourceRoot, List<Path> libraries,
                     BiFunction<AlgorithmPlugin, Build, T> action) throws IOException {
        Path file = source.toAbsolutePath().normalize();
        Path root = sourceRoot == null ? null : sourceRoot.toAbsolutePath().normalize();
        if (root != null && !file.startsWith(root))
            throw new IllegalArgumentException("Select a Java source under the module's source root.");
        var project = new Sources(root);
        String main = (root == null ? file.getFileName() : root.relativize(file)).toString().replace('\\', '/');
        project.read(main, file);
        return run(project, main, libraries, action);
    }

    private static <T> T run(Sources project, String main, List<Path> libraries,
                             BiFunction<AlgorithmPlugin, Build, T> action) throws IOException {
        String fileName = main.substring(main.lastIndexOf('/') + 1);
        if (!fileName.endsWith(".java") || !SourceVersion.isIdentifier(fileName.substring(0, fileName.length() - 5)))
            throw new IllegalArgumentException("Use the public class name as the Java file name.");
        try (var session = new Session()) {
            session.stage(libraries);
            long start = System.nanoTime();
            compile(project, main, session);
            long compileMs = (System.nanoTime() - start) / 1_000_000;
            String name = session.classes.keySet().stream()
                    .filter(key -> key.contains(".") && fileName.equals(key.substring(key.lastIndexOf('.') + 1) + ".java"))
                    .filter(key -> project.root == null || main.equals(key.replace('.', '/') + ".java"))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException(
                            "Declare a public AlgorithmPlugin class in a named package matching " + main + "."));
            if (project.root == null) project.text.put(name.replace('.', '/') + ".java", project.text.remove(main));
            var build = new Build(Map.copyOf(project.text), session.classes.size(), compileMs,
                    List.copyOf(session.hashes));
            var loader = session.loader();
            Thread thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                return action.apply(loader.create(name), build);
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    /** Reuse the compiled snapshot, but do not share plugin or dependency statics between checks. */
    static AlgorithmPlugin fresh(AlgorithmPlugin original) {
        var type = original.getClass();
        if (type.getClassLoader() instanceof PluginLoader loader)
            return loader.session.loader().create(type.getName());
        try {
            return type.getConstructor().newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalArgumentException("The plugin needs a working public no-argument constructor.", failure);
        }
    }

    /** List candidate names, but open and include only the units actually requested by javac. */
    private static final class Sources {
        final Path root;
        final Map<String, String> text = new TreeMap<>();
        int remaining = MAX_BYTES;

        Sources(Path root) { this.root = root; }

        private boolean directory(Path path) {
            for (Path dir = path; dir != null && root != null && dir.startsWith(root); dir = dir.getParent())
                if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) return false;
            return true;
        }

        String read(String relative, Path file) throws IOException {
            if (text.containsKey(relative)) return text.get(relative);
            if (!directory(file.getParent()) || !Files.isRegularFile(file, NOFOLLOW_LINKS))
                throw new IllegalArgumentException("Select a regular Java file without symbolic links.");
            if (text.size() >= MAX_FILES) throw new IOException("Include at most 64 Java files.");
            byte[] bytes;
            try (var input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                // Allow a UTF-8 BOM and CRLF on disk. The limit applies to the submitted LF text.
                bytes = input.readNBytes(2 * remaining + 4);
            }
            String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                    .replace("\r\n", "\n").replace('\r', '\n');
            if (source.startsWith("\uFEFF")) source = source.substring(1);
            remaining -= source.getBytes(StandardCharsets.UTF_8).length;
            if (remaining < 0) throw new IOException("Keep all Java files within 512 KiB.");
            if (source.isBlank()) throw new IOException("The Java source is empty.");
            ExportSafety.source(relative, source);
            text.put(relative, source);
            return source;
        }

        List<JavaFileObject> candidates(String pkg) throws IOException {
            if (root == null || !pkg.isEmpty() && !SourceVersion.isName(pkg)) return List.of();
            var dir = root.resolve(pkg.replace('.', '/'));
            if (!directory(dir)) return List.of();
            var units = new ArrayList<JavaFileObject>();
            try (var paths = Files.newDirectoryStream(dir, "*.java")) {
                for (Path path : paths) {
                    var name = path.getFileName().toString();
                    if (SourceVersion.isIdentifier(name.substring(0, name.length() - 5))
                            && Files.isRegularFile(path, NOFOLLOW_LINKS))
                        units.add(new Unit(root.relativize(path).toString().replace('\\', '/')));
                }
            }
            return units;
        }

        final class Unit extends SimpleJavaFileObject {
            final String relative;

            Unit(String relative) {
                super(URI.create("memory:///" + relative), Kind.SOURCE);
                this.relative = relative;
            }

            @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) throws IOException {
                return read(relative, root == null ? null : root.resolve(relative));
            }
        }
    }

    private static void compile(Sources project, String main, Session session) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("Use a full JDK with a Java 17 compiler or newer.");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            var sdk = AlgorithmPlugin.class.getProtectionDomain().getCodeSource();
            if (sdk == null) throw new IllegalStateException("Cannot locate the SDK on disk.");
            var classpath = new ArrayList<Path>();
            classpath.add(Path.of(sdk.getLocation().toURI()));
            classpath.addAll(session.jars);
            files.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
            files.setLocationFromPaths(StandardLocation.SOURCE_PATH, List.of());
            var output = new ForwardingJavaFileManager<>(files) {
                @Override public Iterable<JavaFileObject> list(Location location, String pkg,
                                                               Set<JavaFileObject.Kind> kinds, boolean recurse)
                        throws IOException {
                    if (location == StandardLocation.SOURCE_PATH && kinds.contains(JavaFileObject.Kind.SOURCE))
                        return project.candidates(pkg);
                    if (location == StandardLocation.CLASS_PATH && pkg.startsWith("org.dnacontainer.sdk.testing"))
                        return List.of();
                    return super.list(location, pkg, kinds, recurse);
                }

                @Override public String inferBinaryName(Location location, JavaFileObject file) {
                    if (file instanceof Sources.Unit unit)
                        return unit.relative.substring(0, unit.relative.length() - 5).replace('/', '.');
                    return super.inferBinaryName(location, file);
                }

                @Override public JavaFileObject getJavaFileForOutput(Location location, String name,
                                                                     JavaFileObject.Kind kind, FileObject sibling) {
                    var bytes = new ByteArrayOutputStream();
                    session.classes.put(name, bytes);
                    return new SimpleJavaFileObject(URI.create("memory:///" + name + kind.extension), kind) {
                        @Override public OutputStream openOutputStream() { return bytes; }
                    };
                }
            };
            var task = compiler.getTask(Writer.nullWriter(), output, diagnostics,
                    List.of("--release", "17", "-proc:none", "-implicit:class", "-Xprefer:source"),
                    null, List.of(project.new Unit(main)));
            if (!task.call()) {
                String detail = diagnostics.getDiagnostics().stream()
                        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR).findFirst()
                        .map(d -> (d.getSource() == null ? main : d.getSource().getName()) +
                                " at line " + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT))
                        .orElse(main);
                throw new IllegalArgumentException("Cannot compile " + detail.substring(0, Math.min(500, detail.length())));
            }
        } catch (URISyntaxException invalid) {
            throw new IllegalStateException("Cannot locate the SDK on disk.", invalid);
        } catch (RuntimeException failure) {
            // javac wraps exceptions raised by a helper's getCharContent callback.
            if (failure.getCause() instanceof ExportSafety.Finding finding) throw finding;
            throw failure;
        }
    }

    /** Match the isolated runner's class path. No access to neighbouring JARs in the Maven repository. */
    private static final class Session implements AutoCloseable {
        final Map<String, ByteArrayOutputStream> classes = new HashMap<>();
        final List<Path> jars = new ArrayList<>();
        final List<String> hashes = new ArrayList<>();
        final List<PluginLoader> loaders = new ArrayList<>();
        Path directory;
        URL[] urls;

        void stage(List<Path> libraries) throws IOException {
            urls = new URL[libraries.size()];
            if (libraries.isEmpty()) return;
            directory = Files.createTempDirectory("dna-sdk-");
            int remaining = 50 * 1024 * 1024;
            byte[] buffer = new byte[16384];
            for (Path library : libraries) {
                Path target = directory.resolve(String.format(Locale.ROOT, "%04d.jar", jars.size()));
                urls[jars.size()] = target.toUri().toURL();
                jars.add(target);
                try (var input = Files.newInputStream(library, NOFOLLOW_LINKS);
                     var output = Files.newOutputStream(target)) {
                    var digest = MessageDigest.getInstance("SHA-256");
                    for (int n; (n = input.read(buffer)) != -1;) {
                        remaining -= n;
                        if (remaining < 0) throw new IOException("Keep dependencies within 50 MiB.");
                        output.write(buffer, 0, n);
                        digest.update(buffer, 0, n);
                    }
                    hashes.add(HexFormat.of().formatHex(digest.digest()));
                } catch (NoSuchAlgorithmException impossible) {
                    throw new AssertionError(impossible);
                }
                try (var jar = new JarFile(target.toFile())) {
                    var manifest = jar.getManifest();
                    if (manifest == null) continue;
                    String path = manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
                    if (path == null) continue;
                    for (String item : path.split("\\s+"))
                        if (!item.matches("[a-zA-Z0-9_./+-]*") || item.startsWith("/") || item.contains(".."))
                            throw new IOException("JAR manifest Class-Path must stay within the project libraries.");
                }
            }
        }

        PluginLoader loader() {
            var loader = new PluginLoader(this);
            loaders.add(loader);
            return loader;
        }

        @Override public void close() throws IOException {
            for (var loader : loaders) loader.close();
            for (Path jar : jars) Files.deleteIfExists(jar);
            if (directory != null) Files.deleteIfExists(directory);
        }
    }

    private static final class PluginLoader extends URLClassLoader {
        private static final String SDK = "org.dnacontainer.sdk.";
        private static final Set<String> CONTRACTS = Set.of("AlgorithmPlugin", "Category", "Descriptor",
                "DnaConstraintPlugin", "DnaOptimisationPlugin", "ErrorCorrectionPlugin", "FileEncoderPlugin",
                "FrameCodec", "OrderedFrameCodec", "Parameter", "Reversible", "ExecutionContext");
        final Session session;

        PluginLoader(Session session) {
            super(session.urls, ClassLoader.getPlatformClassLoader());
            this.session = session;
        }

        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith(SDK) && CONTRACTS.contains(name.substring(SDK.length())))
                return AlgorithmPlugin.class.getClassLoader().loadClass(name);
            var output = session.classes.get(name);
            if (output == null) return super.loadClass(name, resolve);
            var type = findLoadedClass(name);
            if (type == null) type = defineClass(name, output.toByteArray(), 0, output.size());
            if (resolve) resolveClass(type);
            return type;
        }

        AlgorithmPlugin create(String name) {
            try {
                var type = loadClass(name);
                if (!AlgorithmPlugin.class.isAssignableFrom(type) || !Modifier.isPublic(type.getModifiers())
                        || Modifier.isAbstract(type.getModifiers()))
                    throw new IllegalArgumentException(name + " must be a public, concrete AlgorithmPlugin class.");
                return type.asSubclass(AlgorithmPlugin.class).getConstructor().newInstance();
            } catch (NoSuchMethodException missing) {
                throw new IllegalArgumentException(name + " needs a public no-argument constructor.", missing);
            } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
                throw new IllegalArgumentException("Cannot instantiate " + name + ".", failure);
            }
        }
    }
}
