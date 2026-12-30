package org.dnacontainer.sdk;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable metadata for one release. See <a href="package-summary.html#descriptor">fields and targets</a>. */
public record Descriptor(String id, String label, Category category, int formatVersion, String implementationVersion,
                         Set<String> backends, Set<String> targets, List<Parameter> parameters, boolean legacy) {
    private static final Pattern COMMUNITY_ID = Pattern.compile("[a-z][a-z0-9.-]{2,63}");
    private static final Pattern VERSION = Pattern.compile("(?:0|[1-9][0-9]{0,8})(?:[.](?:0|[1-9][0-9]{0,8})){2}");
    /** {@return whether the ID follows the community naming rules}
     * @param id proposed identifier, for example {@code org.example.length} */
    public static boolean validId(String id) {
        return id != null && COMMUNITY_ID.matcher(id).matches() && !id.contains("..") && !id.endsWith(".");
    }
    /** {@return whether the release uses three canonical decimal components, for example {@code 1.0.0}} */
    public static boolean validVersion(String version) {
        return version != null && VERSION.matcher(version).matches();
    }
    /** Copies collections and checks identifiers, labels, a positive format version and unique parameter names. */
    public Descriptor {
        checkIdentifier(id);
        checkLabel(label);
        Objects.requireNonNull(category);
        if (formatVersion < 1) throw new IllegalArgumentException("Format versions start at 1.");
        checkIdentifier(implementationVersion);
        backends = Set.copyOf(backends);
        targets = Set.copyOf(targets);
        parameters = List.copyOf(parameters);
        if (backends.isEmpty() || targets.isEmpty())
            throw new IllegalArgumentException("Specify at least one backend and target.");
        backends.forEach(Descriptor::checkIdentifier);
        targets.forEach(Descriptor::checkIdentifier);
        if (!parameters.isEmpty()) Parameter.schemaJson(parameters);
    }

    private static void checkIdentifier(String text) {
        if (text == null || !text.matches("[a-zA-Z0-9][a-zA-Z0-9._+-]{0,127}"))
            throw new IllegalArgumentException("Invalid identifier.");
    }

    static void checkLabel(String text) {
        if (text == null || text.isBlank() || text.length() > 200 || text.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid display label.");
    }
    /** {@return immutable settings with defaults applied} Unknown names and invalid values are rejected.
     * @param supplied explicit parameter values keyed by name, or an empty map to use all defaults */
    public Map<String, String> resolve(Map<String, String> supplied) {
        var result = new HashMap<String, String>();
        int bytes = 0;
        for (Parameter parameter : parameters) {
            String value = supplied.getOrDefault(parameter.name(), parameter.defaultValue());
            parameter.validate(value);
            bytes += parameter.name().length() + value.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > 8192)
                throw new IllegalArgumentException("Resolved parameter names and values exceed 8192 UTF-8 bytes.");
            result.put(parameter.name(), value);
        }
        if (!result.keySet().containsAll(supplied.keySet()))
            throw new IllegalArgumentException("Unknown algorithm parameter.");
        return Map.copyOf(result);
    }
}
