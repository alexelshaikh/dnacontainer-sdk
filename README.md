# DNAContainer Java SDK

**[Developer guide](docs/index.html)** · [Try ByteFrames](#export-in-one-run) · [Create an algorithm](#create-an-algorithm) · [Open the offline report](report.html)

**SDK 0.5.0 · Beta** lets you write a file encoder, a payload error correction algorithm, a DNA optimisation or a DNA constraint in Java. Export **one `submission.json`** containing your sources, exact Maven library references, metadata and test matrix. Export runs locally and uploads nothing.

Start with the versioned source ZIP or the standalone SDK repository. If you downloaded the ZIP, compare its SHA-256 with the checksum on the download page before unpacking it. You can build, test and inspect your export without an account. Submitting for review requires a participating DNAContainer installation.

Open `docs/index.html` in your browser to read the guide offline. Keep the unpacked SDK folder together so the guide can load its styles, scripts and examples.

## First run

Install a full **JDK 17 or newer**. Check that `java -version` and `javac -version` both report version 17 or later. The included Maven Wrapper downloads Maven and dependencies on first use. Open a terminal in the **SDK folder** containing this README, `mvnw` and `pom.xml`.

| Platform | Install the SDK locally | Start the project wizard |
| --- | --- | --- |
| Windows PowerShell | `.\mvnw.cmd install` | `java -jar target/dnacontainer-sdk-0.5.0.jar init` |
| macOS or Linux | `./mvnw install` | `java -jar target/dnacontainer-sdk-0.5.0.jar init` |

The first command tests and installs the SDK in your local Maven repository. It also builds `target/dnacontainer-sdk-0.5.0.jar`. You can now [export ByteFrames](#export-in-one-run) directly or run the second command to start a new project.

On Windows, use `.\mvnw.cmd` wherever the examples below use `./mvnw`. If an archive tool removed the executable bit on Unix, run `chmod +x mvnw` once.

**Run this only on trusted projects you developed.** Export compiles and executes your code and its dependencies with your local permissions. Keep other people's submissions in a separate review environment.

## Create an algorithm

1. Start the wizard from the terminal or open the SDK in IntelliJ IDEA and run **Create Algorithm**.
2. Choose file encoding, error correction, DNA optimisation or DNA constraint. Give your algorithm a name, stable ID, version, package and class. Enter authors and license if known. Choose a **new directory** for the project.
3. Open the generated `pom.xml` as a Maven project in IntelliJ. Edit the implementation in `src/main/java` and its test in `src/test/java`. Run `./mvnw test` from the **new project folder**. Its README lists the exact paths for your chosen class.
4. Choose **Export** followed by your class name in the IntelliJ run selector. Once the checks pass, open **`target/<ClassName>/submission.json`** in the [offline report](#read-the-report-offline) or [import it in the private portal](#prepare-a-submission).

For a terminal without a graphical desktop, supply the project options directly. Replace the sample details with your own. The categories are `ENCODER`, `ECC`, `OPTIMISATION` and `CONSTRAINT`. Run `java -jar target/dnacontainer-sdk-0.5.0.jar init --help` for the available options.

Run these three commands from the **SDK folder**. The first creates `my-encoder` beside the SDK. Run it only once. After each edit, repeat the test and export commands.

```sh
java -jar target/dnacontainer-sdk-0.5.0.jar init --directory ../my-encoder --category ENCODER --name "My encoder" --id org.example.my-encoder --package org.example.encoder --class MyEncoder --version 1.0.0
./mvnw -f ../my-encoder/pom.xml test
java -jar target/dnacontainer-sdk-0.5.0.jar ../my-encoder/src/main/java/org/example/encoder/MyEncoder.java
```

### Tests and export

| Action | What runs | Result for MyEncoder |
| --- | --- | --- |
| Maven `test` | Your JUnit tests under `src/test/java` | Test reports in `../my-encoder/target/surefire-reports/` |
| **Export MyEncoder** or the last command above | The SDK compiles the current source, runs its mandatory checks and measures performance | `../my-encoder/target/MyEncoder/submission.json` |

These are separate steps. The standard export does not run your JUnit suite. A failed export leaves any previous JSON in place. Check the console for a successful export and use the exact path it prints.

## Export in one run

**Try ByteFrames.** After [installing the SDK](#first-run), run the exporter from this directory.

```sh
java -jar target/dnacontainer-sdk-0.5.0.jar example/src/main/java/org/example/ByteFrames.java
```

The console lists the checks, measurements and absolute path to **`example/target/ByteFrames/submission.json`**. ByteFrames works offline once built. **Preview only** means you still need to [supply the implementation authors and license](#export-a-private-draft) before review.

**In IntelliJ IDEA**, open the SDK directory containing this README as a Maven project. Choose **Export ByteFrames** in the run configuration selector and click **Run**. To try the parallel encoder, choose **Export ParallelFrames**. For **Export RankedFrames**, follow the [Maven library example](#multiple-source-files-and-maven-libraries) first.

**To edit and run the example project**, link [example/pom.xml](example/pom.xml) as a Maven project in the SDK window. If you open the example on its own, [install the SDK locally](#run-the-examples) first. Run [ExportSubmission.main()](example/src/test/java/org/example/ExportSubmission.java) without arguments for ByteFrames or pass `ParallelFrames`, `TripleCopy`, `SwapPairs` or `LengthLimit`. If IntelliJ reports that the file is outside the module source root, check that the Maven window lists `sample-algorithms` and reload the Maven projects. The launcher belongs to that module's `src/test/java` directory.

**For your own plugin**, call the SDK from a separate launcher in your development project. Pass the public entry class, which needs a named package and a public no-argument constructor. The exporter compiles your current Java sources against the Java 17 API and SDK, even if an earlier build is on the classpath.

```java
import org.dnacontainer.sdk.testing.SubmissionExport;

public class Export {
    public static void main(String[] args) throws java.io.IOException {
        SubmissionExport.from(MyPlugin.class).export();
    }
}
```

Where submissions are enabled, [import your SDK export](#prepare-a-submission) to preview the catalog entry and private test matrix. Use synthetic test material only. Keep the export private.

## Run the examples

From this directory, install the SDK in your local Maven repository and build the [example project](example/pom.xml).

```sh
./mvnw clean install
./mvnw -f example/pom.xml clean verify
```

These commands run the SDK and sample project tests. The SDK JAR is `target/dnacontainer-sdk-0.5.0.jar`. The example JAR is `example/target/sample-algorithms-1.0.0.jar`. Tests produce a machine-readable JUnit report in `example/target/surefire-reports/TEST-org.example.ExampleTest.xml`.

For a single example, try the following command.

```sh
./mvnw -f example/pom.xml "-Dtest=ExampleTest#evaluationUsesResolvedParameters" test
```

## Multiple source files and Maven libraries

[RankedFrames](math-example/README.md) is a file encoder with separate helper classes and Apache Commons Math. Install the SDK locally first, then build and export this example from the SDK directory.

```sh
./mvnw -B install
./mvnw -B -f math-example/pom.xml verify
java -jar target/dnacontainer-sdk-0.5.0.jar math-example/src/main/java/org/example/ranked/RankedFrames.java
```

In IntelliJ, link [math-example/pom.xml](math-example/pom.xml) to edit the example, then run **Export RankedFrames**. Upload only **`math-example/target/RankedFrames/submission.json`**. No separate source archive, POM or JAR upload is needed.

For your own project, keep the entry class and its helpers under the same module's `src/main/java`, in directories matching their Java packages. Select only the entry class. The SDK follows the sources loaded by the Java compiler, so unrelated examples in the same directory stay out of the export. Classes used only through reflection, generated sources and resource files are outside this discovery process. Review the included files before submitting.

Declare external libraries in the module's `pom.xml` as you would for a normal Maven build. Install the SDK in the local repository used by that build. If the exporter cannot find Maven, set `MAVEN_HOME` to the Maven installation directory in the IntelliJ run configuration or terminal. Maven may download missing dependencies and plugins.

The export records the resolved compile and runtime JARs, including transitive dependencies, in classpath order with their coordinates, sizes and SHA-256 checksums. Test-only libraries stay local. Keep the module's runtime dependencies small, since unused direct dependencies can also appear on its classpath.

The JSON references the libraries by their exact checksums. It contains no third-party binaries or local repository paths. You can submit a project with a new library without prior approval. The reviewer needs copies of the matching JARs for the isolated build.

| Export limit | Maximum |
| --- | ---: |
| Source files, including the entry class | 64 |
| Combined Java source, normalized UTF-8 | 512 KiB |
| Source field including file paths and library references | 640 KiB |
| Resolved external JARs | 256 |
| Combined external JAR size | 50 MiB |
| Test report | 64,000 characters |
| Complete `submission.json`, including the report | 1 MiB |

## Choose a contract

Each implementation describes one algorithm in one category. For SDK export, use `Map<String,String>` for resolved settings `C` and `String` for one digital frame `S`. Include the target `file` for file encoders, `payload` for error correction and optimisation, or `strand` for constraints. Examples use synthetic inputs.

| SDK interface | Example | Sample input and result | Limitation |
| --- | --- | --- | --- |
| `FileEncoderPlugin<C,S>` | [ByteFrames](example/src/main/java/org/example/ByteFrames.java) | Bytes 27 and 228 in an eight-character frame produce `ACGTTGCA`. | This simple decoder needs every frame in order. Width must be a positive multiple of four. |
| `ErrorCorrectionPlugin<C,S>` | [TripleCopy](example/src/main/java/org/example/TripleCopy.java) | `AC` becomes `AAACCC`. A read of `ATACCG` recovers `AC`. | One changed character per triple is correctable. Two matching errors could conceal a wrong value. |
| `DnaOptimisationPlugin<C,S>` | [SwapPairs](example/src/main/java/org/example/SwapPairs.java) | `ACGT` becomes `CATG`. Applying it again restores `ACGT`. | Zero overhead. An odd final character stays in place. |
| `DnaConstraintPlugin<C,S>` | [LengthLimit](example/src/main/java/org/example/LengthLimit.java) | With a limit of three, `ACG` returns 0 and `ACGT` returns 1. | Read-only. Bit 0 means the configured length was exceeded. |

## Adapt the starter project

1. Use the [project wizard](#create-an-algorithm) to start with a working implementation, JUnit test, Maven Wrapper and IntelliJ run configuration.
2. Give the algorithm a persistent ID and an English name. Set the supported backends (`classic`, `native`) and targets. Only declare combinations you tested. For example, Native has no address error-correction step.
3. Declare any [configurable parameters](#declare-algorithm-parameters) in your [Descriptor](src/main/java/org/dnacontainer/sdk/Descriptor.java). Use the supplied settings when you open or evaluate the algorithm.
4. Work with the supplied data and settings only. Keep state local to each call. Check `AlgorithmPlugin.checkCancelled()` at entry and during long loops. Use the [SDK execution context](#run-independent-work-in-parallel) for parallel work.
5. Add reference inputs and expected results, then run `./mvnw clean verify` in your project.

For the API guide, open the [package overview](src/main/java/org/dnacontainer/sdk/package-info.java) or generate `target/apidocs/index.html` in the SDK directory.

```sh
javadoc --release 17 -quiet -notimestamp -encoding UTF-8 -d target/apidocs -sourcepath src/main/java -subpackages org.dnacontainer.sdk
```

### Declare algorithm parameters

[ByteFrames](example/src/main/java/org/example/ByteFrames.java) has no settings. Its descriptor uses `List.of()`. To let a user choose a value, follow [LengthLimit](example/src/main/java/org/example/LengthLimit.java). It declares one [Parameter](src/main/java/org/dnacontainer/sdk/Parameter.java) in the descriptor’s parameter list.

```java
List.of(new Parameter("limit", "Maximum length", "integer", "8", 1L, 16384L,
        "Flag frames longer than this limit.", "bases", List.of()))
```

The first six arguments are the stable name, display label, type, default value, minimum and maximum. The six-argument constructor still works. The last three add help text, a unit and a list of allowed values. Defaults and supplied values are strings.

| Type | How to declare it |
|---|---|
| `integer` | Use decimal text such as `"8"`. Bounds are inclusive. Use `null` for an omitted bound. |
| `boolean` | Use `"true"` or `"false"` and two `null` bounds. |
| `string` | Use two `null` bounds. For a menu, supply up to 16 distinct choices including the default, such as `List.of("short", "long")`. Leave the list empty for free text. |

Use `descriptor.resolve(supplied)` to apply defaults and reject unknown names or invalid values. For example, `plugin.descriptor().resolve(Map.of())` gives LengthLimit its default of 8. With `Map.of("limit", "3")`, `ACG` passes and `ACGT` is flagged. See the [example test](example/src/test/java/org/example/ExampleTest.java). Check relationships between settings in your own tests.

Declare up to 16 parameters. Keep descriptions within 400 characters, units within 32 and each value within 1,024. The schema and the combined names and resolved values each have an 8 KiB UTF-8 limit.

The SDK writes `parameterSchema` and the number of `parameterChecks` to the matrix inside `submission.json`. Check **Parameters** in [report.html](report.html) before sharing. All four categories support settings. The submission is read-only. After approval and activation, users choose values under **Algorithm parameters** in a container definition. The workspace snapshot and ZIP preserve those values with the build identity. Older builds without a schema keep their original defaults.

### Run independent work in parallel

SDK 0.5.0 adds [ExecutionContext](src/main/java/org/dnacontainer/sdk/ExecutionContext.java) for all four categories. A sequential implementation still works. For parallel execution, split independent work into indexed tasks. Each task should write to its own output slot so that timing cannot change the order. The [ParallelFrames example](example/src/main/java/org/example/ParallelFrames.java) uses this approach.

```java
import java.util.function.IntFunction;
import org.dnacontainer.sdk.ExecutionContext;

class Frames {
    static String[] encode(int count, IntFunction<String> encodeFrame) {
        String[] result = new String[count];
        ExecutionContext.current().parallelFor(0, count, i -> {
            result[i] = encodeFrame.apply(i);
        });
        return result;
    }
}
```

`ExecutionContext.current().parallelism()` gives the maximum parallelism for this call, including the caller. `parallelFor(from, to, operation)` includes `from` and excludes `to`. It waits for the tasks to finish. Nested loops run sequentially. Outside a managed call the default is one. Use the SDK helpers throughout the operation and avoid independent threads or pools.

In a local test, use `ExecutionContext.call(2, () -> plugin.violations(settings, strand))` for a constraint. The method can throw `Exception`. Compare the result with the same call at one. CPU allocation may differ between writing and reading, so preserve the exact output format at every level.

To try a scaling run with up to four CPUs, execute this command from the SDK root after installation.

```sh
java -jar target/dnacontainer-sdk-0.5.0.jar example/src/main/java/org/example/ParallelFrames.java --max-parallelism 4
```

The Java equivalent is `SubmissionExport.from(ParallelFrames.class).maxParallelism(4).export()`. The limit accepts integers from 1 to 8, default 8. It controls the [local scaling measurements](#read-the-cpu-scaling-results). The service assigns CPUs independently for each workspace operation.

### Versioning

- The algorithm ID names the same family across implementations. For community submissions, `Descriptor.validId` checks 3 to 64 lowercase letters, digits, dots and hyphens, starting with a letter. Consecutive dots and a final dot are invalid.
- The implementation version identifies a release, such as `1.0.0`. Use `Descriptor.validVersion` to check it. Keep the same version during a requested review revision. Changes to a released implementation require a new version.
- The positive format version identifies how to interpret stored frames. Increase it when that representation becomes incompatible. Include original-format fixtures and a recovery plan for previous versions.
- Record the SDK version, resolved settings, step order and digest of the tested package alongside your report. A change to a default must leave old data readable with the original settings.

### Size, integrity and resource checks

For file codecs, `strandCount(int)` is a safe upper bound on the number of frames. The actual count can depend on content. Return the inclusive ends of all monotonic size intervals from `sizingCheckpoints`, in ascending order through the requested limit. Include zero for a zero-byte limit. If the bound rises monotonically throughout the interval, a single endpoint suffices. Check the sizes on both sides of each transition. Use checked arithmetic and reject unsupported sizes.

Verify the original length and SHA-256 before returning decoded bytes. Reject malformed or incomplete inputs explicitly. Describe the data needed by the decoder, the order in which frames must arrive, and how duplicate or damaged frames affect the result. For reversible transforms, account for the exact number of positions reserved before encoding.

[ContractChecks](src/main/java/org/dnacontainer/sdk/testing/ContractChecks.java) provides reusable tests with no test-framework dependency. The [example tests](example/src/test/java/org/example/ExampleTest.java) cover empty input, fixed boundaries, all 256 byte values, hash mismatches, bad parameters, invalid frames, recovery, concurrent calls and pre-interrupted execution. Add your own maximum-size and in-flight cancellation tests. Measure peak memory and temporary storage, execution time, work per object and frame count over representative inputs. Keep the workload, hardware and Java version with the results. The test kit runs the code in your JVM. Use it only with trusted source.

## Export a private draft

For a submission, credit the people who wrote the code and specify its applicable license name or SPDX identifier. The SDK supplies neither value automatically. The wizard creates a local `submission.properties`. For the basic IntelliJ examples, copy the [settings template](example/submission.properties.example) to `example/submission.properties` beside [example/pom.xml](example/pom.xml). Fill in both lines in UTF-8 and run the export again.

```properties
authors=
license=
```

Git ignores this local file. Its values appear in the export and can appear in the catalog. For your own Maven project with sources under `src/main/java`, place the file beside that module's `pom.xml`. Command-line flags `--authors` and `--license` or the Java methods below override the corresponding file values.

```java
static Path export(String implementationAuthors, String licenseId) throws IOException {
    return SubmissionExport.from(MyPlugin.class)
            .authors(implementationAuthors)
            .license(licenseId)
            .export();
}
```

Use `from(Path.of("MyPlugin.java"))` for a file outside the Maven source tree. Use `.width(192)` to choose a supported test width between 8 and 4096 bases in multiples of four. The default is 192. Use `.export(Path.of("submission.json"))` to choose the destination. The default is `target/<ClassName>/submission.json` in the source module or current directory. Success replaces the previous file. **If an export fails, any earlier file remains unchanged.** Fix the reported problem and export again before uploading.

To document the processor, use `.cpu("Your CPU model")` or the optional CLI flag. Omit this if you prefer to leave the model blank.

```sh
java -jar target/dnacontainer-sdk-0.5.0.jar example/src/main/java/org/example/ByteFrames.java --cpu "Your CPU model"
```

The properties file, CLI flags and `.notes(...)` also accept `description`, `institution`, `methodReference`, `doi`, `projectUrl`, `limitations`, `costModel`, `examples`, `dependencies` and `buildInstructions`. Credit a published method separately in `methodReference` and `doi`. The SDK fills in technical defaults from the descriptor and measured frame counts. Describe time and memory requirements yourself when they matter.

### Check private information

The SDK checks selected source files and exported metadata locally for likely credentials, including private-key headers, common token formats, literal passwords and URLs containing sign-in details. A match stops export. Review the indicated file and line or metadata field. Move sensitive values out of the project and run the checks again. This check can miss private information. Inspect the sources, author details and optional fields before sharing.

### Required checks and test matrix

Every export compiles the normalized UTF-8 source stored in the JSON file. With the descriptor defaults, the SDK checks metadata, repeatability, concurrent calls and cancellation. File encoders must pass sizing, frame format, integrity and malformed-input checks. The SDK decodes on a fresh instance with separately loaded plugin classes so the decoder cannot rely on state left by encoding. Reversible steps must respect capacity or overhead and recover the original input. Constraints must give repeatable results.

For configurable algorithms the SDK varies one parameter at a time. It exercises declared integer bounds, both boolean values and each listed choice, and checks rejection of unknown names and invalid values. Add tests for combinations and any free-text rules. Benchmark timings cover the defaults only.

**Parallel output and cross-decoding** compares results at parallelism 1 and 2. A reversible algorithm must decode at either setting what it wrote at the other. A constraint must report the same flags. This required check still runs with `--max-parallelism 1`. A speedup is optional.

Ordered encoders also run the [workspace checks](#ordered-file-encoders) at widths 4, 116 and 128, plus a 512 KiB test with 65,536 frames at width 32. The four-base case tests compatibility independently of the selected benchmark width. A failed check or benchmark round trip stops export. Runtime speed has no pass threshold. Keep testing algorithm-specific semantics, limits and failure cases in your project.

## Read the report offline

Open [report.html](report.html) from the SDK in a modern browser. Drop your `submission.json` onto the page or choose **Open submission.json**. Select a workload and metric to compare the algorithm with the included references. The viewer runs locally without a network connection. **Print report** opens the browser's print dialog, where you can save a PDF. **Close** clears the page. Only the original JSON is needed for review.

### What the matrix measures

The SDK runs **12 synthetic workloads**. Three input families cover 256, 4096 and 16384 bytes each. They cycle through all byte values, contain only zeros or use deterministic Java `Random(42L)` data. Three further 4096-byte inputs cover alternating bits, sparse bytes and repeated UTF-8 text. The [benchmark profile](src/main/java/org/dnacontainer/sdk/testing/BenchmarkProfile.java) defines each input and its checksum.

For each dataset the SDK starts with 12 warm-ups and seven timed runs. The median absolute deviation (MAD) measures how far times typically fall from the median. If the MAD exceeds 15% of the median for any measured method or direction, the SDK adds 12 warm-ups and 14 timed runs once. It pools all 21 measurements to calculate the median, MAD and range. Warm-ups never enter the results.

The report records the creation time, workload checksums, resolved parameters, frame width, parallelism and configuration checksum. Compare runs with the same settings. A separate probe changes one base. A file encoder must reject corruption or recover the original data. A reversible optimisation may have no error detection. For constraints the matrix shows the number of flagged frames.

| Category | Reference for the same workload |
| --- | --- |
| File encoding | RotatingTre with the complete portable v1 codebook and direct two-bit encoding |
| Error correction | Triple repetition with majority decoding |
| DNA optimisation | Adjacent pairs swapped |
| DNA constraint | GC fraction outside the inclusive 40–60% interval |

The [RotatingTre reference](src/main/java/org/dnacontainer/sdk/testing/RotatingTreReference.java) uses DNAContainer’s complete portable v1 byte codebook. Its rotating ternary method adapts [Goldman et al. (2013)](https://doi.org/10.1038/nature11875). Use the codebook identifier and SDK version when reporting measurements.

Each speed ratio divides the reference median by the submitted algorithm’s median for the same dataset and direction. **2×** means half the elapsed time in that local run. The reference may implement a different rule or error model. Check correctness, coverage and overhead separately. These timings vary with hardware, load and JVM and do not predict workspace throughput.

For file encoders the SDK rotates the order of three methods in one JVM on identical bytes and frame widths. Each verifies SHA-256. Direct two-bit encoding maps each pair of bits to one of A, C, G and T. Both references use ordered, A-padded payload frames and omit Direct v2 chunk identifiers, length fields and CRC-8.

Effective density is the original bits divided by all output bases including padding. Allocated bytes are the median for the measuring thread over one full run, excluding setup, checks, other threads and native memory. This metric differs from peak memory usage and can be unavailable. The report includes OS name, architecture, available processor count, Java version and VM name. The SDK collects no hostname or username. Inspect your own source and optional fields before sharing.

The private `testReport` field of `dna-submission-v3` contains the SDK matrix v2. Its project summary includes the file and compiled class counts, source size, library count and size, and compilation time. The checksum binds the report to the normalized sources and library references. The portal also checks the algorithm ID, category and version against the matrix. Keep the file private. Reviewers verify code independently.

A separate JUnit run is optional. The compatibility method `SubmissionExport.write(file, descriptor, source, report, notes)` now also compiles and checks the source. It accepts a matching descriptor and one passing Surefire suite with no skipped cases. Only the counts are added. Never attach a raw XML report containing local paths or environment details.

### Read the CPU scaling results

The regular 12-workload matrix uses parallelism 1. Its separate `scaling` table measures the submitted algorithm on 16,384 bytes of seeded random input. It tests 1, 2, 4 and 8 up to the smaller of the available processor count and the selected maximum. For example, a limit of 6 on an eight-CPU system measures 1, 2 and 4. Each level uses 12 warm-ups and seven timed runs.

Compare the same direction across levels. **Speedup** divides the one-CPU median by the median at the selected level. **Efficiency** divides that speedup by the number of CPUs. A drop from 8 ms to 4 ms with four CPUs gives 2× speedup and 50% efficiency. Short tasks can slow down when scheduling costs outweigh the savings. Constraints report evaluation only.

Server verification runs with a one-CPU quota. It checks compatibility at both logical settings but cannot confirm multi-CPU throughput. The higher levels remain measurements from the author's machine.

### How reviewers compare timings

Reviewers can repeat the benchmarks on their server. The server compares speed ratios separately for each dataset and direction. Constraints have one evaluation time. For a matching SDK report, a difference above 20% against the primary reference also triggers the extra measurements on the server. File encoders use RotatingTre as their primary reference.

The comparison uses `abs(server ratio / SDK ratio - 1)`. For example, 2× in the SDK and 1.5× on the server differ by 25%. A difference up to 20% is **Verified**, above 20% through 40% is **Deviation**, and above 40% is **Significant deviation**. Unmatched results or a relative MAD above 15% on either side give **Inconclusive**. These labels help reviewers assess reproducibility. Speed and timing agreement never determine approval.

## Prepare a submission

Run your tests and benchmarks locally in the SDK. The submission page lets you inspect the exported results without compiling or running your code.

Check the installed SDK and export format with `java -jar target/dnacontainer-sdk-0.5.0.jar --version`. The export summary, offline `report.html` viewer and submission page also show the SDK version.

| SDK | Export format | Test matrix | Submission |
| --- | --- | --- | --- |
| 0.5.0 | `dna-submission-v3` | v2 · 12 datasets and CPU scaling | Current format |
| 0.4.0 | `dna-submission-v3` | v2 · 12 datasets | Supported |
| 0.2.0 | `dna-submission-v2` | v1 · 3 datasets | Supported |
| 0.1.0 | `dna-submission-v1` | v1 · 3 datasets | Supported |

Earlier supported exports remain usable. To reproduce a previous run, keep the original JSON, project sources, matching SDK and dependency versions, JDK and test settings together. Use the same workload and configuration when comparing measurements across runs.

To include CPU scaling and the parallel correctness checks, make a copy of the previous export before running SDK 0.5.0. If the file uses an unknown format or its SDK and matrix versions disagree, return to your original project and create a fresh export. Keep the algorithm version unchanged when correcting SDK compatibility and leave the JSON as the exporter wrote it.

1. Open **Algorithms → Submit an algorithm → Import submission.json** and select the file printed by the SDK. Metadata, parameter definitions, source and test report are read-only.
2. Check the catalog entry and private review material. You can preview a file with missing authors or license. Add any missing details to `submission.properties` in your SDK project before submitting.
3. Make corrections in your SDK project. Set the algorithm ID and implementation version in the `Descriptor`. Update the source or [export settings](#export-a-private-draft), export again and choose **Replace SDK export**.
4. Choose **Check availability**, confirm your rights and select **Submit for review**. To continue later, **Save draft** keeps one private copy for 30 days after the last save.

For **Submit a revision**, keep the original ID, implementation version, name and category. Choose **Import revised submission.json**, answer each review point, confirm your rights again and select **Submit revision**. An administrator can approve and enable the version together or defer activation.

<a id="ordered-file-encoders-in-the-private-pilot"></a>

## Ordered file encoders

Start with [ByteFrames](example/src/main/java/org/example/ByteFrames.java) or [RankedFrames](math-example/README.md). Provide a public Java 17 entry class with a public no-argument constructor. Implement `FileEncoderPlugin<Map<String,String>,String>`. Return an [OrderedFrameCodec](src/main/java/org/dnacontainer/sdk/OrderedFrameCodec.java) from `open`. Use a unique ID, format version 1, Classic and Native, and both file and text targets. The submitted label and version must match the descriptor.

The host handles frame numbering, order and alignment. The plugin receives a positive width divisible by four. A full frame holds exactly `width / 4` bytes. Return exactly `ceil(size / (width / 4))` frames, including zero for empty input. Return one sizing checkpoint at the requested limit. The final frame must still have the full width. Use only A, C, G and T.

Each invocation is independent. Large files split at frame boundaries into batches of up to 512 KiB and 65,536 frames. Encoding a batch must yield exactly its corresponding frames from the complete object. Implement `decodeChunk` to validate and recover an individual batch. Implement `decodeFrames` to additionally verify the supplied object digest. The host checks length and SHA-256 after reassembly. Test malformed frames, repeated runs and batch boundaries.

The operator reviews the source separately and runs the isolated build and checks. An administrator can approve and enable the version together or defer activation. Preserve each released implementation, as archived data depends on the exact build.

## Other workspace profiles

You can submit all four categories. To use a reviewed implementation in a workspace, target **Classic and Native** and format version **1**. Meet the workspace contract for every supported parameter value. Export tests also support experiments outside the following profiles, so a passing export alone does not establish workspace compatibility.

| Category | Start with | What the workspace expects |
| --- | --- | --- |
| Error correction | [TripleCopy](example/src/main/java/org/example/TripleCopy.java) | Target `payload`. For a protected width divisible by 12, capacity must be one third of that width. The review tests recovery from a single substitution. |
| DNA optimisation | [SwapPairs](example/src/main/java/org/example/SwapPairs.java) | Target `payload`. Accept a frame width divisible by four. Preserve length and recover the original on reversal. |
| DNA constraint | [LengthLimit](example/src/main/java/org/example/LengthLimit.java) | Target `strand`. Return a repeatable violation mask. A nonzero value flags that strand in the quality report. The constraint does not change the stored strand. |

### Combining stages in a workspace

Export and submit one algorithm at a time. A definition can combine any built-in or community file encoder with one community optimisation, one payload error correction method and up to eight report-only constraints with distinct IDs. The workspace records the exact build and resolved settings for each selection. Community correction replaces built-in payload Reed–Solomon. Address correction is separate. Classic supports None or Reed–Solomon and Native uses None.

On write the host applies community optimisation, then community correction, to each complete file data frame including its identifier. Both run before GC padding and permutation. Reading reverses the order. Treat the frame as opaque and keep operations deterministic across independent batches. Native root descriptors retain their own layout.

Let `F` be the frame space after built-in overhead. With community correction the file encoder gets `4 × floor(F / 12)` bases, including when community optimisation also runs. With community optimisation alone it gets `4 × floor(F / 4)`. The host fills unused outer positions with A. Only an ordered community file encoder requires the host's 16-base frame number. Other encoders supply their own headers. See the [worked example](docs/index.html#workspace-stages).

Older combined profiles keep their original direct two-bit layout and transform only the body after the frame number. New definitions select the stages independently.

## Distribution

The SDK and examples use the [Apache License, Version 2.0](LICENSE) (`Apache-2.0`). Their JARs include `META-INF/LICENSE`. The SDK JAR also includes the [Apache Maven Wrapper attribution](NOTICE) in `META-INF/NOTICE`. The project wizard copies the wrapper, its attribution and the license for the example into your new project.

The SDK has not been published to a public Maven repository. For your own submission, identify the license that applies to your implementation and ensure you have permission to share the source and dependencies.
