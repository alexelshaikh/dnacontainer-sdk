"""Build a reproducible SDK source archive locally. No Git or network operations."""
import argparse
import hashlib
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parents[1]
PROJECT = "dnacontainer-sdk"
EXAMPLES = ("ByteFrames", "LengthLimit", "ParallelFrames", "SwapPairs", "TripleCopy", "RankedFrames")


def inventory():
    """Keep local plugin projects, reports, binaries and personal configuration out of releases."""
    names = {
        ".gitattributes", ".gitignore", ".github/package_sdk.py", ".github/verify.py",
        ".github/workflows/verify.yml", ".mvn/wrapper/maven-wrapper.properties", "mvnw", "mvnw.cmd",
        ".run/Create Algorithm.run.xml", "LICENSE", "NOTICE", "README.md", "CHANGELOG.md", "CONTRIBUTING.md",
        "report.html", "docs/index.html", "docs/sdk-guide.css", "docs/sdk-guide.js",
        "pom.xml", "example/pom.xml", "example/submission.properties.example",
        "math-example/pom.xml", "math-example/README.md", "math-example/submission.properties.example",
    }
    names.update(f".run/Export {example}.run.xml" for example in EXAMPLES)

    def java(tree, classes):
        names.update(tree + "/" + name + ".java" for name in classes.split())

    main = "src/main/java/org/dnacontainer/sdk"
    tests = "src/test/java/org/dnacontainer/sdk"
    java(main, """AlgorithmPlugin Category Descriptor DnaConstraintPlugin DnaOptimisationPlugin
                  ErrorCorrectionPlugin ExecutionContext FileEncoderPlugin FrameCodec OrderedFrameCodec
                  Parameter Reversible package-info""")
    java(main + "/testing", """BenchmarkEnvironment BenchmarkProfile ContractChecks ExportBenchmark ExportChecks
        ExportDiagnostics ExportReport ExportSafety ExportScaling MavenLibraries ParameterSchema ProjectTemplates
        ProjectWizard RotatingTreReference SourceBuild StageReference SubmissionExport SubmissionProject TwoBitReference""")
    java(tests, "ContractTest ExecutionContextTest RotatingTreReferenceTest SubmissionExportTest")
    java(tests + "/example", "ByteFrames ExampleTest LengthLimit SwapPairs TripleCopy")
    java(tests + "/testing", """BenchmarkProfileTest BenchmarkStabilityTest ExportBenchmarkTest ExportChecksTest
        ExportSafetyTest ExportScalingTest MavenLibrariesTest ParameterSchemaTest ProjectWizardTest SourceBuildTest
        StageReferenceTest SubmissionProjectTest TwoBitReferenceTest""")
    java("example/src/main/java/org/example", " ".join(EXAMPLES[:-1]))
    java("example/src/test/java/org/example", "ExampleTest ExportSubmission")
    java("math-example/src/main/java/org/example/ranked", "RankedAlphabet RankedCodec RankedFrames")
    java("math-example/src/test/java/org/example/ranked", "ExportSubmission RankedFramesTest")
    return frozenset(names)


FILES = inventory()


def version(files):
    pom = ET.fromstring(files["pom.xml"])
    value = pom.findtext("{*}version", "")
    if pom.findtext("{*}artifactId") != PROJECT or not re.fullmatch(r"(?:0|[1-9]\d{0,8})(?:\.(?:0|[1-9]\d{0,8})){2}", value):
        raise ValueError("Check the SDK artifact ID and numeric release version.")
    for module in ("example", "math-example"):
        example = ET.fromstring(files[f"{module}/pom.xml"])
        versions = [d.findtext("{*}version") for d in example.findall("{*}dependencies/{*}dependency")
                    if d.findtext("{*}artifactId") == PROJECT]
        if versions != [value]:
            raise ValueError("Align the example dependencies with the SDK release.")
    if (f'SDK_VERSION = "{value}"'.encode() not in files["src/main/java/org/dnacontainer/sdk/AlgorithmPlugin.java"]
            or f"Java SDK {value}<".encode() not in files["docs/index.html"]
            or f"## {value} ".encode() not in files["CHANGELOG.md"]):
        raise ValueError("Align the SDK API, guide and changelog with the release version.")
    return value


def write_zip(files, archive):
    with zipfile.ZipFile(archive, "x") as package:
        for name, data in sorted(files.items()):
            # Fixed date, archive order, Unix permissions and uncompressed bytes.
            entry = zipfile.ZipInfo(f"{PROJECT}/{name}")
            entry.create_system = 3
            entry.external_attr = (0o100755 if name == "mvnw" else 0o100644) << 16
            package.writestr(entry, data)
    return f"{hashlib.sha256(archive.read_bytes()).hexdigest()}  {archive.name}\n"


def read_sources(folder):
    files = {}
    for name in sorted(FILES):
        path = folder / name
        if path.resolve(strict=True) != path or not stat.S_ISREG(path.lstat().st_mode):
            raise ValueError("Use a local SDK checkout without linked release inputs.")
        text = path.read_text(encoding="utf-8")
        files[name] = (text.replace("\n", "\r\n") if name == "mvnw.cmd" else text).encode("utf-8")
    return files


def build():
    files = read_sources(ROOT)
    release = version(files)
    target = ROOT / "target"
    if target.resolve() != target:
        raise ValueError("Choose a local build directory.")
    target.mkdir(exist_ok=True)
    destination = Path(tempfile.mkdtemp(prefix="release-", dir=target))
    archive = destination / f"{PROJECT}-{release}.zip"
    checksum = write_zip(files, archive)
    (destination / (archive.name + ".sha256")).write_bytes(checksum.encode("ascii"))
    return archive


def check_digest(archive, expected=None):
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    record = f"{digest}  {archive.name}\n"
    if archive.with_suffix(".zip.sha256").read_bytes() != record.encode("ascii"):
        raise ValueError("Invalid archive checksum.")
    if expected is not None and expected.read_text(encoding="ascii") != record:
        raise ValueError("The rebuilt SDK does not match the reviewed filename and SHA-256.")
    return record


def verify(archive):
    """Run the standalone checks from a fresh extraction, preserving local drafts and exports."""
    check_digest(archive)
    with tempfile.TemporaryDirectory(prefix="sdk-zip-") as work, zipfile.ZipFile(archive) as package:
        expected = [f"{PROJECT}/{name}" for name in sorted(FILES)]
        if package.namelist() != expected or package.testzip() is not None:
            raise ValueError("Unexpected archive contents.")
        if (package.getinfo(PROJECT + "/mvnw").external_attr >> 16) != 0o100755:
            raise ValueError("The Unix wrapper must be executable.")
        package.extractall(work)
        project = Path(work) / PROJECT
        (project / "mvnw").chmod(0o755)
        subprocess.run([sys.executable, "-I", "-B", ".github/verify.py"], cwd=project, check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify", action="store_true", help="Build and check the extracted SDK with an empty Maven repository")
    parser.add_argument("--expect", type=Path, help="Compare the rebuilt ZIP with a previously reviewed .sha256 file")
    args = parser.parse_args()
    archive = build()
    print(archive, flush=True)
    print(check_digest(archive, args.expect), end="", flush=True)
    if args.verify:
        verify(archive)
