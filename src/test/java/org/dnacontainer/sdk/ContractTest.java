package org.dnacontainer.sdk;

import org.dnacontainer.sdk.testing.ContractChecks;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ContractTest {
    private static Descriptor descriptor(String id, Set<String> backends, List<Parameter> parameters) {
        return new Descriptor(id, "Test", Category.CONSTRAINT, 1, "1.0.0", backends,
                Set.of("strand"), parameters, false);
    }

    @Test
    void defaultsAreImmutableAndUseTheSameValidationAsUserInput() {
        var flag = new Parameter("enabled", "Enabled", "boolean", "true", null, null);
        var count = new Parameter("count", "Count", "integer", "2", 1L, 3L);
        var parameters = new ArrayList<>(List.of(flag, count));
        var backends = new HashSet<>(Set.of("classic", "native"));
        var descriptor = descriptor("example.sample", backends, parameters);
        parameters.clear();
        backends.clear();
        assertEquals(2, descriptor.parameters().size());
        assertEquals(2, descriptor.backends().size());
        var resolved = descriptor.resolve(Map.of("count", "3"));
        assertEquals(Map.of("enabled", "true", "count", "3"), resolved);
        assertThrows(UnsupportedOperationException.class, () -> resolved.put("count", "4"));
        for (String invalid : List.of("0", "4", "-2", "1.5", "01", "9223372036854775808"))
            assertThrows(IllegalArgumentException.class, () -> descriptor.resolve(Map.of("count", invalid)));
        assertThrows(IllegalArgumentException.class, () -> descriptor.resolve(Map.of("enabled", "Yes")));
        assertThrows(IllegalArgumentException.class, () -> descriptor.resolve(Map.of("extra", "true")));
    }

    @Test
    void communityNamesAndVersionsAreUnambiguous() {
        assertTrue(Descriptor.validId("org.example.step-2"));
        assertTrue(Descriptor.validVersion("0.1.0"));
        for (String id : List.of("gc", "Upper", "../local", "org..example", "example.", "a".repeat(65)))
            assertFalse(Descriptor.validId(id));
        for (String version : List.of("v1.0.0", "1.0", "1.00.0", "1.0.0-alpha", "9999999999.1.2"))
            assertFalse(Descriptor.validVersion(version));
        assertFalse(Descriptor.validId(null));
        assertFalse(Descriptor.validVersion(null));
    }

    @Test
    void rejectsMalformedSchemas() {
        var p = new Parameter("name", "Name", "string", "ok", null, null);
        var backends = Set.of("classic");
        assertThrows(IllegalArgumentException.class, () -> descriptor("bad/id", backends, List.of()));
        assertThrows(IllegalArgumentException.class, () -> descriptor("ok", Set.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> descriptor("ok", backends, List.of(p, p)));
        assertThrows(IllegalArgumentException.class, () -> new Parameter("n", "N", "integer", "5", 1L, 2L));
        assertThrows(IllegalArgumentException.class, () -> new Parameter("n", "N", "boolean", "true", 1L, 2L));
        assertThrows(IllegalArgumentException.class, () -> new Parameter("n", "N", "json", "{}", null, null));
    }

    @Test
    void testKitCatchesAnEncoderThatSkipsIntegrityChecks() {
        FrameCodec<String> invalid = new FrameCodec<>() {
            public int strandCount(int size) { return 1; }
            public List<String> encodeFrames(byte[] data) { return List.of("A"); }
            public byte[] decodeFrames(int size, String hash, Iterable<String> frames) { return new byte[0]; }
        };
        assertThrows(AssertionError.class, () -> ContractChecks.roundTrip(invalid, 1, new byte[0]));
    }

    @Test
    void testsInterruptHandlingWithoutChangingTheCallingThread() {
        ContractChecks.concurrencyAndCancellation(AlgorithmPlugin::checkCancelled);
        assertThrows(AssertionError.class, () -> ContractChecks.concurrencyAndCancellation(() -> {}));
        assertFalse(Thread.currentThread().isInterrupted());
    }
}
