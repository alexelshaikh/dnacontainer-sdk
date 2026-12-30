package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.Parameter;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ParameterSchemaTest {
    private static Descriptor descriptor(List<Parameter> parameters) {
        return new Descriptor("org.example.rule", "Rule", Category.CONSTRAINT, 1, "1.0.0",
                Set.of("classic"), Set.of("strand"), parameters, false);
    }

    private static Parameter text(String name, String value) {
        return new Parameter(name, "Text", "string", value, null, null);
    }

    @Test
    void canonicalSchemaPreservesOrderEscapingAndExactIntegerBounds() {
        var choices = new ArrayList<>(List.of("b\\c", "a"));
        var mode = new Parameter("z", "Mode \"x\"", "string", "b\\c", null, null, "Größe 🧬", "ms", choices);
        choices.clear();
        assertThrows(UnsupportedOperationException.class, () -> mode.choices().clear());
        var count = new Parameter("a", "Count", "integer", "0", Long.MIN_VALUE, Long.MAX_VALUE);
        var parameters = List.of(mode, count);
        assertEquals("[{\"name\":\"z\",\"label\":\"Mode \\\"x\\\"\",\"type\":\"string\",\"defaultValue\":\"b\\\\c\","
                + "\"minimum\":null,\"maximum\":null,\"description\":\"Größe 🧬\",\"unit\":\"ms\",\"choices\":[\"b\\\\c\",\"a\"]},"
                + "{\"name\":\"a\",\"label\":\"Count\",\"type\":\"integer\",\"defaultValue\":\"0\","
                + "\"minimum\":\"-9223372036854775808\",\"maximum\":\"9223372036854775807\","
                + "\"description\":\"\",\"unit\":\"\",\"choices\":[]}]", ParameterSchema.json(parameters));
        var rule = descriptor(parameters);
        assertEquals(Map.of("z", "b\\c", "a", "0"), rule.resolve(Map.of()));
        assertEquals("a", rule.resolve(Map.of("z", "a")).get("z"));
        assertThrows(IllegalArgumentException.class, () -> rule.resolve(Map.of("z", "other")));
    }

    @Test
    void validatesChoicesAndFieldLimitsAtDeclaration() {
        for (var choices : List.of(List.of("a", "a"), List.of("b"), List.of("a", "x".repeat(1025)),
                List.of("a", "b\nc"))) {
            assertThrows(IllegalArgumentException.class, () ->
                    new Parameter("p", "P", "string", "a", null, null, "", "", choices));
        }
        assertThrows(IllegalArgumentException.class, () ->
                new Parameter("p", "P", "boolean", "true", null, null, "", "", List.of("true")));
        String label = "L".repeat(200), description = "D".repeat(400), unit = "u".repeat(32);
        var p = new Parameter("p", label, "string", "x".repeat(1024), null, null, description, unit, List.of());
        assertThrows(IllegalArgumentException.class, () -> p.validate("x".repeat(1025)));
        assertThrows(IllegalArgumentException.class, () ->
                new Parameter("p", label + "L", "string", "", null, null, description, unit, List.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new Parameter("p", label, "string", "", null, null, description + "D", unit, List.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new Parameter("p", label, "string", "", null, null, description, unit + "u", List.of()));
        for (String invalid : List.of("\t", "\u007f", "\u0085", "\u2028", "\u2029", "\ud800", "\udc00")) {
            assertThrows(IllegalArgumentException.class, () -> text("p", invalid));
            assertThrows(IllegalArgumentException.class, () -> p.validate(invalid));
        }
    }

    @Test
    void boundsBothTheNumberOfParametersAndTheNumberOfChoices() {
        assertEquals("[]", ParameterSchema.json(List.of()));
        assertEquals(0, ParameterSchema.checkCount(List.of()));
        var choices = IntStream.range(0, 16).mapToObj(String::valueOf).toList();
        var parameters = IntStream.range(0, 16).mapToObj(i ->
                new Parameter("p" + i, "P", "string", "0", null, null, "", "", choices)).toList();
        assertEquals(16, descriptor(parameters).parameters().size());
        assertEquals(2 + 16 * (15 + 2), ParameterSchema.checkCount(parameters));
        var extra = new ArrayList<>(parameters);
        extra.add(text("more", ""));
        assertThrows(IllegalArgumentException.class, () -> descriptor(extra));
        assertThrows(IllegalArgumentException.class, () -> ParameterSchema.json(extra));
        assertThrows(IllegalArgumentException.class, () -> ParameterSchema.json(List.of(extra.get(0), extra.get(0))));
        var tooMany = new ArrayList<>(choices);
        tooMany.add("16");
        assertThrows(IllegalArgumentException.class, () ->
                new Parameter("p", "P", "string", "0", null, null, "", "", tooMany));
    }

    @Test
    void testsOnlyDeclaredBoundsAndCountsTheDefaultOnce() {
        var fixed = new Parameter("fixed", "Fixed", "integer", "2", 2L, 2L);
        var open = new Parameter("open", "Open", "integer", "0", null, null);
        var bounded = new Parameter("n", "Count", "integer", "0", Long.MIN_VALUE, Long.MAX_VALUE);
        var flag = new Parameter("flag", "Flag", "boolean", "true", null, null);
        assertEquals(2 + 3 + 1 + 5 + 2, ParameterSchema.checkCount(List.of(fixed, open, bounded, flag)));
        assertEquals(List.of(Long.toString(Long.MIN_VALUE), Long.toString(Long.MAX_VALUE)),
                ParameterSchema.cases(List.of(fixed, open, bounded)).stream()
                        .filter(ParameterSchema.Case::valid).map(ParameterSchema.Case::value).toList());
    }

    @Test
    void schemaLimitUsesUtf8BytesIncludingDefaultsAndJsonStructure() {
        var a = text("a", "€".repeat(1024));
        var b = text("b", "€".repeat(1024));
        int remaining = 8192 - ParameterSchema.json(List.of(a, b, text("c", ""))).getBytes(StandardCharsets.UTF_8).length;
        String tail = "€".repeat(remaining / 3) + "x".repeat(remaining % 3);
        var exact = List.of(a, b, text("c", tail));
        assertEquals(8192, ParameterSchema.json(exact).getBytes(StandardCharsets.UTF_8).length);
        assertEquals(tail, descriptor(exact).resolve(Map.of()).get("c"));
        var oversized = List.of(a, b, text("c", tail + "x"));
        assertThrows(IllegalArgumentException.class, () -> ParameterSchema.json(oversized));
        assertThrows(IllegalArgumentException.class, () -> descriptor(oversized));
    }

    @Test
    void resolvedLimitIncludesNamesAndImplicitDefaultsAtExactly8192Bytes() {
        var rule = descriptor(List.of("a", "b", "c", "d", "e").stream().map(name -> text(name, "x")).toList());
        var supplied = new HashMap<String, String>();
        for (String key : List.of("a", "b", "c")) supplied.put(key, "é".repeat(1024));
        // Five name bytes, one default byte and 4093 two-byte characters.
        supplied.put("d", "é".repeat(1021));
        assertEquals("x", rule.resolve(supplied).get("e"));
        supplied.put("d", supplied.get("d") + "x");
        assertThrows(IllegalArgumentException.class, () -> rule.resolve(supplied));
    }
}
