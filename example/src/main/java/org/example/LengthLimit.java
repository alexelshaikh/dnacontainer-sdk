package org.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.Category;
import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.DnaConstraintPlugin;
import org.dnacontainer.sdk.Parameter;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only example with one bounded parameter. Bit 0 marks an oversized frame. */
public final class LengthLimit implements DnaConstraintPlugin<Map<String, String>, String> {
    private static final Descriptor DESCRIPTION = new Descriptor("org.example.length-limit", "Length limit",
            Category.CONSTRAINT, 1, "1.0.0", Set.of("classic", "native"), Set.of("strand"),
            List.of(new Parameter("limit", "Maximum length", "integer", "8", 1L, 16384L,
                    "Flag frames longer than this limit.", "bases", List.of())), false);

    @Override public Descriptor descriptor() { return DESCRIPTION; }

    @Override public int violations(Map<String, String> settings, String strand) {
        AlgorithmPlugin.checkCancelled();
        int limit = Integer.parseInt(DESCRIPTION.resolve(settings).get("limit"));
        return strand.length() > limit ? 1 : 0;
    }
}
