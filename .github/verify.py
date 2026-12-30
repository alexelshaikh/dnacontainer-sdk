"""Verify a clean SDK checkout on Windows or Linux. All builds and exports stay local."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
VERSION = ET.parse(ROOT / "pom.xml").findtext("{*}version")
JAR = ROOT / f"target/dnacontainer-sdk-{VERSION}.jar"
MODULES = ("example", "math-example")
EXAMPLES = {"ByteFrames": "ENCODER", "ParallelFrames": "ENCODER", "TripleCopy": "ECC", "RankedFrames": "ENCODER",
            "SwapPairs": "OPTIMISATION", "LengthLimit": "CONSTRAINT"}


def build(module, repo, goal="verify", directory=ROOT):
    wrapper = directory / ("mvnw.cmd" if os.name == "nt" else "mvnw")
    subprocess.run([wrapper, "-B", "-ntp", f"-Dmaven.repo.local={repo}", "-f", module / "pom.xml",
                    "clean", goal], cwd=directory, check=True)


def cli(repo, *args):
    subprocess.run(["java", f"-Dmaven.repo.local={repo}", "-jar", JAR, *args], cwd=ROOT, check=True)


def check_jars():
    artifacts = [JAR]
    for module in MODULES:
        pom = ET.parse(ROOT / module / "pom.xml")
        artifacts.append(ROOT / module / "target" / f"{pom.findtext('{*}artifactId')}-{pom.findtext('{*}version')}.jar")
    for artifact in artifacts:
        with ZipFile(artifact) as package:
            assert package.read("META-INF/LICENSE") == (ROOT / "LICENSE").read_bytes()
            if artifact == JAR:
                assert package.read("META-INF/NOTICE") == (ROOT / "NOTICE").read_bytes()


def check_configuration(name, parameters=None):
    config = ET.parse(ROOT / ".run" / f"{name}.run.xml").find("configuration")
    assert config.find("module").get("name") == "dnacontainer-sdk"
    options = {o.get("name"): o.get("value") for o in config.findall("option")}
    launcher = "SubmissionExport" if parameters else "ProjectWizard"
    assert options["MAIN_CLASS_NAME"] == "org.dnacontainer.sdk.testing." + launcher
    assert options["WORKING_DIRECTORY"] == "$PROJECT_DIR$"
    assert options.get("PROGRAM_PARAMETERS") == parameters


def check_matrix(draft, category, checksum):
    header, report = draft["testReport"].splitlines()
    assert header == "DNAContainer SDK matrix v2" and len(draft["testReport"]) <= 64000
    matrix = json.loads(report)
    assert matrix["sha256"] == checksum
    assert matrix["category"] == draft["category"] == category
    assert matrix["algorithmId"] == draft["algorithmId"]
    assert matrix["version"] == draft["version"] and matrix["sdk"] == VERSION
    assert matrix["checks"] and matrix["runtime"]["processors"] > 0
    assert "Parallel output and cross-decoding" in matrix["checks"]
    levels = [n for n in (1, 2, 4, 8) if n <= matrix["runtime"]["processors"]]
    assert [sample["parallelism"] for sample in matrix["scaling"]] == levels
    for sample in matrix["scaling"]:
        assert sample["forwardNs"] > 0 and sample["forwardMadNs"] >= 0
        if category == "CONSTRAINT":
            assert sample["reverseNs"] == sample["reverseMadNs"] == 0
        else:
            assert sample["reverseNs"] > 0 and sample["reverseMadNs"] >= 0
    assert matrix["profile"] == "sdk-synthetic-v2" and matrix["seed"] == 42
    config = json.dumps(matrix["config"], ensure_ascii=False, separators=(",", ":"))
    assert hashlib.sha256(config.encode()).hexdigest() == matrix["configSha256"]
    assert matrix["config"]["width"] == matrix["width"]
    assert len(matrix["rows"]) == 12 and len({r["dataset"] for r in matrix["rows"]}) == 12
    assert {r["bytes"] for r in matrix["rows"]} == {256, 4096, 16384}
    for row in matrix["rows"]:
        assert re.fullmatch("[0-9a-f]{64}", row["inputSha256"])
        stats = row["stats"]
        assert stats["forwardMinNs"] <= row["forwardNs"] <= stats["forwardMaxNs"]
        assert stats["reverseMinNs"] <= row["reverseNs"] <= stats["reverseMaxNs"]
        assert stats["forwardMadNs"] >= 0 and stats["reverseMadNs"] >= 0
        assert stats["allocatedBytes"] >= -1
        assert row["bases"] == row["frames"] * matrix["width"]
        assert row["referenceFrames"] > 0 and row["referenceStats"]["forwardMadNs"] >= 0
        if category == "ENCODER":
            assert row["secondary"]["frames"] > 0
        else:
            assert "secondary" not in row
    return matrix["project"]


def export(module, source, category, repo, ranked=False):
    cli(repo, source)
    folder = module / "target" / source.stem
    output = folder / "submission.json"
    assert list(folder.iterdir()) == [output] and output.stat().st_size <= 1024 * 1024
    draft = json.loads(output.read_text(encoding="utf-8"))
    assert draft["schema"] == "dna-submission-v3" and draft["sdkVersion"] == VERSION
    files = sorted(source.parent.glob("*.java")) if ranked else [source]
    sources = {p.relative_to(module / "src/main/java").as_posix(): p.read_text(encoding="utf-8-sig") for p in files}
    library_bytes = 0
    if ranked:
        math = repo / "org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar"
        library_bytes = math.stat().st_size
        digest = hashlib.sha256(math.read_bytes()).hexdigest()
        text = ("// DNAContainer project v2\n// main org.example.ranked.RankedFrames\n"
                f"// jar org.apache.commons:commons-math3:3.6.1 {library_bytes} {digest}\n")
        for path, code in sorted(sources.items()):
            length = len(code.encode("utf-16-le")) // 2
            text += f"// file {path} {length}\n{code}\n"
    else:
        text = source.read_text(encoding="utf-8-sig")
    assert text == draft["source"]
    checksum = hashlib.sha256(text.encode("utf-8")).hexdigest()
    assert draft["sourceSha256"] == checksum
    project = check_matrix(draft, category, checksum)
    assert project["files"] == len(sources) and project["classes"] >= len(sources)
    assert project["sourceBytes"] == sum(len(code.encode("utf-8")) for code in sources.values())
    assert project["libraries"] == int(ranked) and project["libraryBytes"] == library_bytes
    assert project["compileMs"] >= 0
    return draft


def check_starter(category, workspace, repo):
    module = workspace / ("Starter " + category)
    identifier = "org.example.demo-" + category.lower()
    cli(repo, "init", "--category", category, "--name", "Demo algorithm", "--id", identifier,
        "--package", "org.example.demo", "--class", "DemoAlgorithm", "--version", "1.2.3",
        "--authors", "Example author", "--license", "Apache-2.0", "--directory", module)
    assert (module / ".run/Export DemoAlgorithm.run.xml").is_file()
    assert (module / "LICENSE-example.txt").read_bytes() == (ROOT / "LICENSE").read_bytes()
    for name in ("NOTICE", ".gitattributes", "mvnw", "mvnw.cmd", ".mvn/wrapper/maven-wrapper.properties"):
        assert (module / name).read_bytes() == (ROOT / name).read_bytes()
    build(module, repo, directory=module)
    source = module / "src/main/java/org/example/demo/DemoAlgorithm.java"
    draft = export(module, source, category, repo)
    assert draft["algorithmId"] == identifier and draft["version"] == "1.2.3"
    assert draft["authors"] == "Example author" and draft["license"] == "Apache-2.0"


def verify(workspace):
    repo = workspace / "repository"
    repo.mkdir()
    os.environ["MAVEN_USER_HOME"] = str(workspace / "maven-home")
    build(ROOT, repo, "install")
    for module in MODULES:
        build(ROOT / module, repo)
    check_jars()
    subprocess.run(["javadoc", "--release", "17", "-quiet", "-Werror", "-Xdoclint:all,-missing", "-notimestamp",
                    "-encoding", "UTF-8", "-d", "target/apidocs", "-sourcepath", "src/main/java",
                    "-subpackages", "org.dnacontainer.sdk"], cwd=ROOT, check=True)
    assert (ROOT / "report.html").is_file()
    for name, category in EXAMPLES.items():
        ranked = name == "RankedFrames"
        module = ROOT / ("math-example" if ranked else "example")
        package = module / "src/main/java" / ("org/example/ranked" if ranked else "org/example")
        source = package / f"{name}.java"
        check_configuration("Export " + name, source.relative_to(ROOT).as_posix())
        export(module, source, category, repo, ranked)
    check_configuration("Create Algorithm")
    for category in sorted(set(EXAMPLES.values())):
        check_starter(category, workspace, repo)


if __name__ == "__main__":
    if not __debug__:
        raise SystemExit("Run SDK verification without -O so all checks are active.")
    with tempfile.TemporaryDirectory(prefix="sdk-") as temp:
        verify(Path(temp).resolve())
