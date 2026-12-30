package org.dnacontainer.sdk.testing;

import static org.dnacontainer.sdk.testing.SubmissionExport.quote;

/** Reproduction metadata for the private matrix. Never copy environment variables or JVM arguments. */
record BenchmarkEnvironment(String os, String arch, int processors, String cpu, String javaVersion, String vm) {
    static BenchmarkEnvironment current(String cpu) {
        return new BenchmarkEnvironment(property("os.name"), property("os.arch"),
                Runtime.getRuntime().availableProcessors(), cpu,
                Runtime.version().version().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(".")),
                property("java.vm.name"));
    }

    private static String property(String key) {
        String label = System.getProperty(key, "").strip();
        return label.matches("[A-Za-z0-9_ .()+@,-]{1,120}") ? label : "Unknown";
    }

    String json() {
        return "{\"os\":" + quote(os) + ",\"arch\":" + quote(arch) + ",\"processors\":" + processors
                + ",\"cpu\":" + quote(cpu) + ",\"javaVersion\":" + quote(javaVersion) + ",\"vm\":" + quote(vm) + "}";
    }
}
