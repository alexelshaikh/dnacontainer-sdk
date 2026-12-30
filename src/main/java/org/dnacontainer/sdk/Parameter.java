package org.dnacontainer.sdk;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.StringJoiner;

/** A named setting with a textual default. See <a href="package-summary.html#parameters">types and bounds</a>. */
public record Parameter(String name, String label, String type, String defaultValue, Long minimum, Long maximum,
                        String description, String unit, List<String> choices) {
    /** A parameter without explanatory text, a unit or a fixed set of choices. */
    public Parameter(String name, String label, String type, String defaultValue, Long minimum, Long maximum) {
        this(name, label, type, defaultValue, minimum, maximum, "", "", List.of());
    }

    /** Validate the default against the same rules as supplied values. Empty choices allow any valid string. */
    public Parameter {
        if (name == null || !name.matches("[a-zA-Z][a-zA-Z0-9._-]{0,95}"))
            throw new IllegalArgumentException("Invalid parameter name.");
        text(name, "label", label, 200);
        if (label.isBlank()) throw new IllegalArgumentException("Provide a label for parameter " + name + ".");
        text(name, "description", description, 400);
        text(name, "unit", unit, 32);
        if (type == null) throw new IllegalArgumentException("Provide a type for parameter " + name + ".");
        if (!"integer".equals(type) && (minimum != null || maximum != null))
            throw new IllegalArgumentException("Only integer parameters may declare bounds. Check " + name + ".");
        if (minimum != null && maximum != null && minimum > maximum)
            throw new IllegalArgumentException("The minimum exceeds the maximum for " + name + ".");
        if (choices == null || choices.size() > 16)
            throw new IllegalArgumentException("Supply at most 16 choices for " + name + ". Use an empty list for none.");
        if (!choices.isEmpty() && !type.equals("string"))
            throw new IllegalArgumentException("Only string parameters may declare choices. Check " + name + ".");
        for (String choice : choices) text(name, "choice", choice, 1024);
        choices = List.copyOf(choices);
        if (new HashSet<>(choices).size() != choices.size())
            throw new IllegalArgumentException("Remove duplicate choices for " + name + ".");
        validate(name, type, defaultValue, minimum, maximum, choices);
    }
    /** Throws {@link IllegalArgumentException} if the type, length or bounds check fails.
     * @param value textual setting to validate by the same rules as the default */
    public void validate(String value) {
        validate(name, type, value, minimum, maximum, choices);
    }

    private static void text(String name, String field, String value, int limit) {
        if (value == null || value.length() > limit || value.codePoints().anyMatch(c ->
                Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE || c == 0x2028 || c == 0x2029))
            throw new IllegalArgumentException("Check the " + field + " for " + name + ". Use up to " + limit
                    + " characters without line breaks or control characters.");
    }

    private static void validate(String name, String type, String value, Long minimum, Long maximum, List<String> choices) {
        text(name, "value", value, 1024);
        switch (type) {
            case "integer" -> {
                long n;
                try {
                    n = Long.parseLong(value);
                    if (!Long.toString(n).equals(value)) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Use a signed 64-bit decimal integer without leading zeros for " + name + ".");
                }
                if (minimum != null && n < minimum || maximum != null && n > maximum)
                    throw new IllegalArgumentException("The value of " + name + " is outside its declared bounds.");
            }
            case "boolean" -> {
                if (!value.equals("true") && !value.equals("false"))
                    throw new IllegalArgumentException("Use true or false for " + name + ".");
            }
            case "string" -> {
                if (!choices.isEmpty() && !choices.contains(value))
                    throw new IllegalArgumentException("Select one of the declared choices for " + name + ".");
            }
            default -> throw new IllegalArgumentException("Use integer, boolean or string for " + name + ".");
        }
    }

    /** {@return the ordered parameter definitions as canonical JSON}
     * @param parameters up to 16 distinct parameters with at most 8192 UTF-8 bytes of schema */
    public static String schemaJson(List<Parameter> parameters) {
        if (parameters.size() > 16) throw new IllegalArgumentException("Use at most 16 parameters.");
        var names = new HashSet<String>();
        var schema = new StringJoiner(",", "[", "]");
        for (Parameter p : parameters) {
            if (!names.add(p.name)) throw new IllegalArgumentException("Duplicate parameter " + p.name + ".");
            var options = new StringJoiner(",", "[", "]");
            p.choices.forEach(choice -> options.add(quote(choice)));
            schema.add("{\"name\":" + quote(p.name) + ",\"label\":" + quote(p.label)
                    + ",\"type\":" + quote(p.type) + ",\"defaultValue\":" + quote(p.defaultValue)
                    + ",\"minimum\":" + bound(p.minimum) + ",\"maximum\":" + bound(p.maximum)
                    + ",\"description\":" + quote(p.description) + ",\"unit\":" + quote(p.unit)
                    + ",\"choices\":" + options + "}");
            if (schema.length() > 8192) throw schemaTooLarge();
        }
        String encoded = schema.toString();
        if (encoded.getBytes(StandardCharsets.UTF_8).length > 8192) throw schemaTooLarge();
        return encoded;
    }

    private static IllegalArgumentException schemaTooLarge() {
        return new IllegalArgumentException("The parameter schema exceeds 8192 UTF-8 bytes. Shorten labels, descriptions or choices.");
    }

    private static String bound(Long value) { return value == null ? "null" : quote(value.toString()); }

    // Parameter text cannot contain control characters.
    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
