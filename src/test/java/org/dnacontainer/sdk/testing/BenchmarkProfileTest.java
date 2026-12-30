package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.example.LengthLimit;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkProfileTest {
    @Test
    void versionPinsAllLabelsSizesAndByteStreamsInOrder() {
        assertEquals("sdk-synthetic-v2", BenchmarkProfile.ID);
        assertEquals(42L, BenchmarkProfile.SEED);
        var samples = BenchmarkProfile.samples();
        assertEquals(12, samples.size());
        var fingerprints = samples.stream().map(sample -> sample.label() + " " + sample.bytes() + " " + sample.sha256())
                .collect(Collectors.joining("\n"));
        assertEquals("c7979eb37f49ba93b597ed7d34227a87266870ebc1d0f34dfc3961701b24516a",
                BenchmarkProfile.sha256(fingerprints.getBytes(StandardCharsets.UTF_8)));
        assertThrows(UnsupportedOperationException.class, samples::clear);
        var inputs = BenchmarkProfile.inputs();
        inputs.get(0).bytes()[0] = 4;
        assertEquals(0, BenchmarkProfile.inputs().get(0).bytes()[0]);
    }

    @Test
    void configDigestUsesCanonicalJsonWithSortedNamesAndUtf8Text() {
        var parameters = Map.of("limit", "8", "Zulu", "\"\\", "Alpha", "\u03c0\n");
        assertEquals("77a3f0efb04d8b344f55eb78d0ee8d52061774c2b651e1de19b7acdbc41dbe8a",
                BenchmarkProfile.configSha256(2, 192, parameters));
        assertNotEquals(BenchmarkProfile.configSha256(2, 192, parameters),
                BenchmarkProfile.configSha256(2, 196, parameters));
        assertThrows(IllegalArgumentException.class,
                () -> BenchmarkProfile.configSha256(2, 192, Map.of("name", "a\u0000b")));
    }

    @Test
    void reportUsesResolvedSettingsAndOneUtcTimestampPerRun() {
        var rule = new LengthLimit();
        var project = new SubmissionProject("org.example.LengthLimit",
                Map.of("org/example/LengthLimit.java", "package org.example;\nclass LengthLimit {}"), List.of());
        var report = new ExportReport(rule.descriptor(), "LengthLimit.java", 192, "0".repeat(64), List.of("Check"),
                ExportBenchmark.measure(rule, 192), ExportScaling.measure(rule, 192, 1),
                BenchmarkEnvironment.current(""), project, 1, 25);
        var matrix = report.matrix();
        assertEquals(matrix, report.matrix());
        assertTrue(matrix.startsWith("DNAContainer SDK matrix v2\n{"));
        assertEquals(2, matrix.lines().count());
        assertTrue(matrix.length() < 64000);
        assertTrue(matrix.contains("\"createdAt\":\"" + report.createdAt() + "\""));
        assertDoesNotThrow(() -> Instant.parse(report.createdAt()));
        assertTrue(matrix.contains("\"profile\":\"sdk-synthetic-v2\",\"seed\":42"));
        assertTrue(matrix.contains("\"config\":{\"formatVersion\":1,\"width\":192,\"parallelism\":1,"
                + "\"parameters\":{\"limit\":\"8\"}}"));
        String hash = BenchmarkProfile.configSha256(1, 192, Map.of("limit", "8"));
        assertTrue(matrix.contains("\"configSha256\":\"" + hash + "\""));
        assertTrue(matrix.contains("\"scaling\":[{\"parallelism\":1,\"forwardNs\":"));
        assertTrue(matrix.contains("\"reverseMadNs\":0}],\"reference\""));
        assertTrue(matrix.contains("\"reference\":\"GC 40-60% (SDK)\""));
        for (var sample : BenchmarkProfile.samples())
            assertTrue(matrix.contains("\"inputSha256\":\"" + sample.sha256() + "\""));
        assertTrue(matrix.contains("\"forwardMadNs\":"));
        assertTrue(matrix.contains("\"reverseMadNs\":0"));
    }
}
