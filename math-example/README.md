# Ranked frames

This example shows how to export an encoder that spans three Java files and uses Apache Commons Math 3.6.1.
The encoder assigns the lowest byte values to four-letter words with the fewest repeated neighbours.
At width 8 the bytes `0` and `1` produce `ACACACAG`. Every frame must arrive in order.

## Try it locally

Use a full JDK 17 or newer. Run these commands from the SDK directory to install the SDK locally and test the example.
On Windows, replace `./mvnw` with `.\mvnw.cmd`.

```sh
./mvnw install
./mvnw -f math-example/pom.xml test
```

1. Open `math-example/pom.xml` as a Maven project in IntelliJ IDEA and wait for dependencies to load.
2. For a submission, copy `submission.properties.example` to `submission.properties` beside the POM and fill in the author and license fields. You can skip this for a private preview.
3. Run [ExportSubmission.main](src/test/java/org/example/ranked/ExportSubmission.java). The SDK compiles the project and runs the required checks and benchmarks.
4. Import **only `math-example/target/RankedFrames/submission.json`** into the portal. The file contains the source, the dependency reference and checksum, and the test matrix.

You can also export directly from the SDK directory with the CLI. This uses the SDK's default description
unless you supply your own in `submission.properties`.

```sh
java -jar target/dnacontainer-sdk-0.5.0.jar math-example/src/main/java/org/example/ranked/RankedFrames.java
```

## How it works

- [RankedFrames](src/main/java/org/example/ranked/RankedFrames.java) declares the encoder and validates its settings.
- [RankedCodec](src/main/java/org/example/ranked/RankedCodec.java) packs four letters per byte, checks final padding and verifies the recovered object's SHA-256.
- [RankedAlphabet](src/main/java/org/example/ranked/RankedAlphabet.java) uses Commons Math to rank all 256 words. Equal scores retain alphabetical order. Repeats can still occur across word boundaries.
- [RankedFramesTest](src/test/java/org/example/ranked/RankedFramesTest.java) checks all byte values against an independent ordering and exercises malformed inputs, frame boundaries and cancellation.

The example is licensed under [Apache-2.0](../LICENSE).
