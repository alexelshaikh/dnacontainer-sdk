# Contributing to the DNAContainer Java SDK

This beta covers the Java 17 plugin contracts, local checks, exporter and examples. Use a pull request for changes to those components. Keep individual algorithm submissions in the private review process described in the [README](README.md).

## Run the checks

Use a full JDK 17 or newer and the included Maven Wrapper. From the SDK root, install the library in your local Maven repository before building the two example projects. On Windows, replace `./mvnw` with `.\mvnw.cmd`.

```sh
./mvnw clean install
./mvnw -f example/pom.xml clean verify
./mvnw -f math-example/pom.xml clean verify
java -jar target/dnacontainer-sdk-0.5.0.jar example/src/main/java/org/example/ByteFrames.java
java -jar target/dnacontainer-sdk-0.5.0.jar example/src/main/java/org/example/ParallelFrames.java --max-parallelism 4
java -jar target/dnacontainer-sdk-0.5.0.jar math-example/src/main/java/org/example/ranked/RankedFrames.java
```

The last two commands compile and run the examples with your local permissions. **Only run code you trust.** Use an isolated review environment for third-party submissions. Each export writes one `submission.json` beneath that module's `target/<ClassName>`. Keep drafts, raw test reports and credentials out of issues and pull requests.

The [verification workflow](.github/workflows/verify.yml) starts with an empty Maven repository on Windows and Ubuntu, with JDK 17, 21 and 25. It builds all three projects, generates and tests a new project for each category, exports all six examples and checks their JSON files. The [checks](.github/verify.py) include the helper sources and external dependency checksum for RankedFrames. They publish no artifacts.

To build a versioned source ZIP and its SHA-256 file, run `python3 -I -B .github/package_sdk.py --verify` with Python 3.11 or newer. On Windows use `python` in place of `python3`. Each run creates a new directory under `target` and prints the path and checksum. Add `--expect path/to/reviewed.zip.sha256` to check both the filename and digest against a previously reviewed release record. Verification runs in a temporary extraction with a fresh Maven cache. It leaves local drafts and previous exports alone.

The [source inventory](.github/package_sdk.py) lists the files in the release. Review it whenever an example, test or source file changes. Keep `mvnw` executable on Unix. Check the version in the POM, Java API, examples, guide and changelog together. Attach only the reviewed ZIP and its matching `.sha256` file to a release. The script has no publishing step.

## Propose a change

- Include a small synthetic example and a regression test. Describe the expected behavior and the JDK you used.
- Keep runtime code compatible with Java 17. Explain any impact on existing plugins, saved frames or submission files.
- For benchmark changes, record the input, width, JVM and repeated measurements. Avoid pass criteria based on elapsed time.
- Update the relevant examples, documentation and [changelog](CHANGELOG.md).
