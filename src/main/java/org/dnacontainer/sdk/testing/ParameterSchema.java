package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.Parameter;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Portable parameter definitions and the single-setting cases required by the SDK exporter. */
public final class ParameterSchema {
    private ParameterSchema() {}

    /** {@return canonical JSON in declaration order, with decimal strings for integer bounds}
     * @param parameters the descriptor's parameter list */
    public static String json(List<Parameter> parameters) {
        return Parameter.schemaJson(parameters);
    }

    /** {@return the number of cases, including the default run, or zero for a parameterless algorithm}
     * @param parameters the descriptor's parameter list */
    public static int checkCount(List<Parameter> parameters) {
        return parameters.isEmpty() ? 0 : 1 + cases(parameters).size();
    }

    record Case(String name, String value, boolean valid, String reason) {}

    // Vary one setting at a time. Avoid a Cartesian product or inferring unbounded numeric limits.
    static List<Case> cases(List<Parameter> parameters) {
        if (parameters.isEmpty()) return List.of();
        var result = new ArrayList<Case>();
        var names = new HashSet<String>();
        for (Parameter p : parameters) {
            names.add(p.name());
            switch (p.type()) {
                case "integer" -> {
                    result.add(new Case(p.name(), "1.5", false, "fractional integer"));
                    if (p.minimum() != null) {
                        if (!p.minimum().toString().equals(p.defaultValue()))
                            result.add(new Case(p.name(), p.minimum().toString(), true, "minimum " + p.minimum()));
                        result.add(new Case(p.name(), BigInteger.valueOf(p.minimum()).subtract(BigInteger.ONE).toString(),
                                false, "below minimum"));
                    }
                    if (p.maximum() != null) {
                        if (!p.maximum().toString().equals(p.defaultValue()))
                            result.add(new Case(p.name(), p.maximum().toString(), true, "maximum " + p.maximum()));
                        result.add(new Case(p.name(), BigInteger.valueOf(p.maximum()).add(BigInteger.ONE).toString(),
                                false, "above maximum"));
                    }
                }
                case "boolean" -> {
                    String opposite = Boolean.toString(!Boolean.parseBoolean(p.defaultValue()));
                    result.add(new Case(p.name(), opposite, true, opposite));
                    result.add(new Case(p.name(), "yes", false, "invalid boolean"));
                }
                case "string" -> {
                    result.add(new Case(p.name(), "x".repeat(1025), false, "overlong string"));
                    if (!p.choices().isEmpty()) {
                        for (int i = 0; i < p.choices().size(); i++) {
                            String choice = p.choices().get(i);
                            if (!choice.equals(p.defaultValue()))
                                result.add(new Case(p.name(), choice, true, "choice " + (i + 1)));
                        }
                        String unknown = "other";
                        while (p.choices().contains(unknown)) unknown += "x";
                        result.add(new Case(p.name(), unknown, false, "undeclared choice"));
                    }
                }
                default -> throw new IllegalArgumentException("Unknown parameter type.");
            }
        }
        String unknown = "unknown";
        while (names.contains(unknown)) unknown += "x";
        result.add(new Case(unknown, "1", false, "undeclared parameter"));
        return result;
    }
}
