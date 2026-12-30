package org.dnacontainer.sdk.testing;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Local, conservative checks for accidental disclosures. Never send text out for verification. */
final class ExportSafety {
    private ExportSafety() {}

    private static final String KEY = "(?i:password|passwd|api[_-]?key|client[_-]?secret|secret|secret[_-]?key"
            + "|(?:api|access|refresh|auth)[_-]?token|(?:secret[_-]?)?access[_-]?key|private[_-]?key)";
    private static final Pattern CREDENTIAL = Pattern.compile(
            "-----BEGIN (?:OPENSSH |RSA |EC |DSA |ENCRYPTED |PGP )?PRIVATE KEY(?: BLOCK)?-----"
            + "|(?<![A-Za-z0-9])(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,}"
            + "|glpat-[A-Za-z0-9_-]{20,}|sk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{32,}"
            + "|sk_live_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]{20,}"
            + "|(?:AKIA|ASIA)[A-Z0-9]{16}\\b|AIza[A-Za-z0-9_-]{35})"
            + "|(?i:\\bBearer\\s+[A-Za-z0-9_./+=-]{16,}|Authorization\\s*:\\s*Basic\\s+[A-Za-z0-9+/=]{12,})"
            + "|(?i:\\b[a-z][a-z0-9+.-]{0,20}://[^\\s/@:?#\"'<>]*:[^\\s/@?#\"'<>]+@)"
            + "|[?&](?:" + KEY + "|(?i:token))=[A-Za-z0-9_./%+=-]{8,}"
            + "|(?<![A-Za-z0-9])" + KEY + "[\"']?\\s*[:=]\\s*[\"'][^\"'\\r\\n]{4,}[\"']");
    private static final Pattern BARE = Pattern.compile("(?<![A-Za-z0-9])" + KEY
            + "\\h*[:=]\\h*[A-Za-z0-9_./%+=-]{8,}(?=\\s|$|[,&#])");
    private static final Set<String> FIELDS = Set.of("name", "authors", "description", "institution",
            "methodReference", "doi", "projectUrl", "license", "limitations", "costModel", "examples",
            "dependencies", "buildInstructions", "cpu", "algorithmId", "parameters", "testReport");

    static void metadata(Map<String, String> fields) {
        fields.forEach(ExportSafety::metadata);
    }

    static void metadata(String key, String value) {
        // The source is checked file-by-file before loading the plugin.
        if ("source".equals(key) || "sourceSha256".equals(key)) return;
        if (CREDENTIAL.matcher(value).find() || BARE.matcher(value).find())
            throw new Finding(FIELDS.contains(key) ? "the " + key + " field" : "the submission metadata");
    }

    static void source(String path, String text) {
        var match = CREDENTIAL.matcher(text);
        if (match.find()) throw sourceFinding(path, text, match.start());
        // Restrict unquoted assignments to comments. A Java variable reference is not a literal.
        var assignment = BARE.matcher(text);
        for (int start = 0; start < text.length();) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            if (assignment.region(start, end).find()) {
                String prefix = text.substring(start, assignment.start());
                if (prefix.contains("//") || prefix.contains("/*") || prefix.stripLeading().startsWith("*"))
                    throw sourceFinding(path, text, assignment.start());
            }
            start = end + 1;
        }
    }

    private static Finding sourceFinding(String path, String text, int start) {
        long line = 1 + text.substring(0, start).chars().filter(c -> c == '\n').count();
        return new Finding(location(path) + " at line " + line);
    }

    static String location(String path) {
        String file = path.substring(path.lastIndexOf('/') + 1);
        return file.matches("[A-Za-z_][A-Za-z0-9_]{0,159}\\.java") && !CREDENTIAL.matcher(file).find()
                ? file : "the Java source";
    }

    static final class Finding extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private Finding(String place) {
            super("Possible credential in " + place + ". Remove the value and export again. "
                    + "Review the other source files and metadata before sharing.");
        }
    }
}
