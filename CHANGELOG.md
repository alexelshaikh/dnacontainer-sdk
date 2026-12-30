# Changelog

## 0.5.0 (Beta)

This first beta brings the Java 17 SDK, six working examples and an offline developer guide together in one source ZIP. Testing and export run on your computer. An installation can offer the SDK while keeping submissions closed.

### Build and test

- Start in IntelliJ or use the Maven Wrapper. The project wizard creates a working example, a test and an export action for each of the four categories.
- Use ByteFrames and ParallelFrames for file encoding, RankedFrames for multiple classes and a Maven library, TripleCopy for payload error correction, SwapPairs for optimisation and LengthLimit for constraints.
- Declare parameters with types, labels, defaults and bounds. Export checks the descriptor, parameters, recovery and repeatability before writing the file.
- Use [ExecutionContext](README.md#run-independent-work-in-parallel) for independent work. The SDK checks output and cross-decoding at parallelism 1 and 2, then measures scaling up to your local budget.

### Export and compare

- Export one `submission.json` with sources, authors, license, parameters and a test matrix. Maven library references include versions, sizes and checksums. Library binaries stay outside the file.
- Open [report.html](report.html) offline to inspect 12 synthetic workloads, reference ratios, timing variation and CPU scaling. The encoder comparisons use portable RotatingTre v1 and direct two-bit encoding.
- Missing authors or license allow a local preview. The portal displays exported fields read-only. Edit your project and export again to make changes.

### Compatibility

- New files use `dna-submission-v3` and SDK matrix v2. The [compatibility table](README.md#prepare-a-submission) covers exports from earlier development versions.
- Classic and Native support independent [workspace stages](README.md#combining-stages-in-a-workspace). Payload correction uses a fixed threefold expansion. Optimisation preserves length. Up to eight distinct community constraints can report violations.
- SDK availability and portal access are separate. A reviewer must approve and enable a specific build before it can be used in a workspace.
