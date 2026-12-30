package org.example.ranked;

import org.dnacontainer.sdk.testing.SubmissionExport;

import java.io.IOException;
import java.util.Map;

/** Run main in your IDE to export the plugin together with its helper classes. */
public final class ExportSubmission {
    private ExportSubmission() {}

    public static void main(String[] args) throws IOException {
        SubmissionExport.from(RankedFrames.class).notes(Map.of(
                "description", "Assign lower byte values to four-letter words with fewer repeated neighbours.",
                "examples", "At width 8 the bytes 0 and 1 produce ACACACAG.",
                "limitations", "All frames are required in order. Equal letters may meet at word boundaries.",
                "costModel", "Rank 256 words once per class loader. Time and memory then scale with padded output."
        )).export();
    }
}
