package org.dnacontainer.sdk.testing;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Data-only view of the project in an SDK export. Reading this format never opens files,
 * resolves libraries or compiles Java. File lengths count UTF-16 code units, including line feeds.
 * Size limits count UTF-8 bytes. The order of the library list is the runtime classpath order.
 */
public final class SubmissionProject {
    /** Maximum byte length of the source field, including file names and dependency records. */
    public static final int MAX_BYTES = 640 * 1024;
    private static final String HEADER = "// DNAContainer project v2\n";
    private static final String ID = "[A-Za-z_][A-Za-z0-9_]*";
    private static final Pattern TYPE = Pattern.compile(ID + "(?:\\." + ID + ")+");
    private static final Pattern PATH = Pattern.compile(ID + "(?:/" + ID + ")+\\.java");
    private static final String PART = "[A-Za-z0-9_][A-Za-z0-9_.+-]{0,127}";
    private static final Pattern COORDINATE = Pattern.compile(PART + "(?::" + PART + "){2,3}");

    /** One exact Maven JAR. No absolute path or download location is exchanged. */
    public record Library(String coordinate, long bytes, String sha256) {
        /** Validate the portable coordinate and pin. */
        public Library {
            if (!COORDINATE.matcher(coordinate).matches() || coordinate.contains("..")
                    || coordinate.contains(".:") || coordinate.endsWith(".") || bytes < 1 || bytes > 50L << 20
                    || !sha256.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid Maven library coordinate, size or SHA-256.");
        }

        /** @return the relative path within a Maven repository */
        public String repositoryPath() {
            String[] part = coordinate.split(":");
            return part[0].replace('.', '/') + "/" + part[1] + "/" + part[2] + "/" + part[1] + "-" + part[2]
                    + (part.length == 4 ? "-" + part[3] : "") + ".jar";
        }
    }

    private final String main;
    private final Map<String,String> sources;
    private final List<Library> libraries;
    private final int sourceBytes;
    private final long libraryBytes;

    SubmissionProject(String main, Map<String, String> sources, List<Library> libraries) {
        if (main == null || main.length() > 160 || !TYPE.matcher(main).matches() || main.startsWith("java.")
                || !sources.containsKey(path(main)))
            throw new IllegalArgumentException("Check the entry class and Java package path.");
        if (sources.isEmpty() || sources.size() > 64 || libraries.size() > 256)
            throw new IllegalArgumentException("Use at most 64 Java files and 256 libraries.");
        int size = 0;
        var paths = new HashSet<String>();
        for (var entry : sources.entrySet()) {
            String name = entry.getKey(), text = entry.getValue();
            if (name.length() > 240 || !PATH.matcher(name).matches() || name.startsWith("java/")
                    || !paths.add(name.toLowerCase(Locale.ROOT)) || text.isBlank() || text.indexOf('\r') >= 0)
                throw new IllegalArgumentException("Invalid or duplicate Java file in the SDK project.");
            size += text.getBytes(UTF_8).length;
            if (size > 512 * 1024) throw new IllegalArgumentException("Combined Java source exceeds 512 KiB.");
        }
        var coordinates = new HashSet<String>();
        long total = 0;
        for (var jar : libraries) {
            if (!coordinates.add(jar.coordinate())) throw new IllegalArgumentException("Duplicate Maven library.");
            total += jar.bytes();
        }
        if (total > 50L << 20) throw new IllegalArgumentException("Combined library size exceeds 50 MiB.");
        this.main = main;
        this.sources = Map.copyOf(sources);
        this.libraries = List.copyOf(libraries);
        this.sourceBytes = size;
        this.libraryBytes = total;
    }

    /** @return fully qualified entry class */
    public String main() { return main; }
    /** @return immutable Java source texts keyed by package-relative path */
    public Map<String,String> sources() { return sources; }
    /** @return runtime JARs in classpath order */
    public List<Library> libraries() { return libraries; }
    /** @return combined size of Java sources in UTF-8 bytes */
    public int sourceBytes() { return sourceBytes; }
    /** @return combined JAR size in bytes */
    public long libraryBytes() { return libraryBytes; }

    private static String path(String type) { return type.replace('.', '/') + ".java"; }

    // Keep existing single-file digests stable. For projects the digest covers the entry point,
    // paths, every source and every library pin. A file can contain arbitrary header-like lines.
    String encode() {
        if (sources.size() == 1 && libraries.isEmpty()) {
            String source = sources.get(path(main));
            if (source.startsWith(HEADER)) throw new IllegalArgumentException("Remove the reserved project header.");
            return source;
        }
        var out = new StringBuilder(HEADER).append("// main ").append(main).append('\n');
        for (var lib : libraries)
            out.append("// jar ").append(lib.coordinate()).append(' ').append(lib.bytes()).append(' ')
                    .append(lib.sha256()).append('\n');
        new TreeMap<>(sources).forEach((name, text) -> out.append("// file ").append(name).append(' ')
                .append(text.length()).append('\n').append(text).append('\n'));
        String encoded = out.toString();
        if (encoded.getBytes(UTF_8).length > MAX_BYTES)
            throw new IllegalArgumentException("The project with its library references exceeds 640 KiB.");
        return encoded;
    }

    /** @return whether the source is a framed, multi-file or dependency-bearing project
     * @param source SDK source field */
    public static boolean bundled(String source) { return source.startsWith(HEADER); }

    /**
     * Read a project from a validated UTF-8 source field with LF line endings.
     * @param source SDK source field
     * @param expectedMain required class for standalone Java, optional for framed projects
     * @return the checked source and dependency snapshot
     * @throws IllegalArgumentException if the format or limits are violated
     */
    public static SubmissionProject parse(String source, String expectedMain) {
        if (source.getBytes(UTF_8).length > MAX_BYTES) throw invalid();
        if (!bundled(source)) {
            if (expectedMain == null) throw invalid();
            return new SubmissionProject(expectedMain, Map.of(path(expectedMain), source), List.of());
        }
        int pos = HEADER.length();
        int end = source.indexOf('\n', pos);
        if (end < 0 || !source.startsWith("// main ", pos) || end < pos + 8) throw invalid();
        String main = source.substring(pos + 8, end);
        if (expectedMain != null && !expectedMain.equals(main)) throw invalid();
        var jars = new java.util.ArrayList<Library>();
        var files = new LinkedHashMap<String,String>();
        pos = end + 1;
        while (pos < source.length()) {
            end = source.indexOf('\n', pos);
            if (end < 0 || end - pos > 640) throw invalid();
            var parts = source.substring(pos, end).split(" ", -1);
            pos = end + 1;
            if (!parts[0].equals("//")) throw invalid();
            if (parts.length == 5 && parts[1].equals("jar") && files.isEmpty() && jars.size() < 256) {
                jars.add(new Library(parts[2], positive(parts[3]), parts[4]));
            } else if (parts.length == 4 && parts[1].equals("file") && files.size() < 64) {
                int count = positive(parts[3]);
                if (count >= source.length() - pos || source.charAt(pos + count) != '\n'
                        || files.putIfAbsent(parts[2], source.substring(pos, pos + count)) != null) throw invalid();
                pos += count + 1;
            } else throw invalid();
        }
        if (files.size() == 1 && jars.isEmpty()) throw invalid();
        return new SubmissionProject(main, files, jars);
    }

    private static int positive(String token) {
        if (!token.matches("[1-9][0-9]{0,7}")) throw invalid();
        return Integer.parseInt(token);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("The SDK project is incomplete or invalid. Export the project again.");
    }
}
