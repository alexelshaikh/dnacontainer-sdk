package org.example;

import org.dnacontainer.sdk.AlgorithmPlugin;
import org.dnacontainer.sdk.testing.SubmissionExport;

import java.io.IOException;
import java.util.Map;

/** Run main in your IDE. The default example is ByteFrames. */
public final class ExportSubmission {
    private ExportSubmission() {}

    public static void main(String[] args) throws IOException {
        Sample sample = sample(args.length == 0 ? "ByteFrames" : args[0]);
        SubmissionExport.from(sample.plugin()).notes(sample.notes())
                // Optional: .authors("Your name").license("Your SPDX identifier")
                .export();
    }

    record Sample(Class<? extends AlgorithmPlugin> plugin, String description, String limitations, String cost, String example) {
        Map<String,String> notes() {
            return Map.of("description", description, "limitations", limitations, "costModel", cost, "examples", example);
        }
    }

    static Sample sample(String name) {
        return switch (name) {
            case "ByteFrames" -> new Sample(ByteFrames.class, "Encode bytes as ordered fixed-width frames.",
                    "The width must be a positive multiple of four. Every frame is required in order.",
                    "Four bases per byte, padded to the frame width. Time and memory scale with the padded output.",
                    "Bytes 27 and 228 at width 8 produce ACGTTGCA.");
            case "ParallelFrames" -> new Sample(ParallelFrames.class, "Encode and decode independent frames in parallel.",
                    "The width must be a positive multiple of four. Every frame is required in order.",
                    "Four bases per byte with final padding. Each task writes to a separate range.",
                    "Bytes 27 and 228 at width 4 produce ACGT followed by TGCA at every CPU allowance.");
            case "TripleCopy" -> new Sample(TripleCopy.class, "Repeat each payload character three times.",
                    "Corrects one substitution per triple. Two matching errors may produce an incorrect result.",
                    "Three output characters per input character. Time and memory scale linearly with input length.",
                    "AC encodes as AAACCC. ATACCG decodes to AC.");
            case "SwapPairs" -> new Sample(SwapPairs.class, "Reverse each pair of adjacent payload characters.",
                    "An unpaired final character stays in place.",
                    "The length stays the same. Time and memory scale linearly with input length.",
                    "ACGT becomes CATG. A second swap restores ACGT.");
            case "LengthLimit" -> new Sample(LengthLimit.class, "Flag strands longer than the configured maximum.",
                    "Read-only length check. Bit 0 marks a violation.",
                    "Constant time and memory per Java string with a single bounded integer setting.",
                    "With limit 3, ACG returns 0 and ACGT returns 1.");
            default -> throw new IllegalArgumentException("Choose ByteFrames, ParallelFrames, TripleCopy, SwapPairs or LengthLimit.");
        };
    }
}
