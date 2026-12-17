"""Run from the checkout after :html-parser:jvmJar :dsl:jvmJar. Requires JDK 17+, Python 3.10+ and Node."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

from corpus import corpus, root, units
from projection import expected, tokenizer, tree


def classpath(out):
    home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    stdlib = home / "caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"
    version = next(line.split('"')[1] for line in (root.parents[1] / "gradle/libs.versions.toml")
                   .read_text().splitlines() if line.startswith("kotlin = "))
    jars = [next((stdlib / version).glob(f"*/kotlin-stdlib-{version}.jar"))]
    properties = (root.parents[1] / "gradle.properties").read_text().splitlines()
    default_version = next(line.split("=", 1)[1] for line in properties if line.startswith("VERSION_NAME="))
    parser_version = os.environ.get("VERSION_NAME", default_version)
    for module in ("html-parser", "dsl"):
        folder = root.parents[1] / module / "build/libs"
        jar = folder / f"{module}-jvm-{parser_version}.jar"
        if not jar.is_file():
            raise SystemExit(f"Build :{module}:jvmJar first. Missing {jar}")
        jars.append(jar)
    return os.pathsep.join(map(str, [out, *jars]))


def encode(value):
    return "-" if value is None else units(value).hex()


def invoke(cp, cases, mode="", probe="Probe"):
    payload = "".join("\t".join([
        "tree" if c["suite"] == "wpt" else "tokens", c["mode"],
        encode(c.get("context", c.get("last"))), encode(c["src"])]) + "\n" for c in cases)
    output = subprocess.run(["java", "-cp", cp, probe, mode], input=payload.encode("ascii"),
                            stdout=subprocess.PIPE, cwd=root, check=True, timeout=100)
    return [json.loads(line) for line in output.stdout.splitlines()]


def check(cp, cases, mode, probe="Probe"):
    raw = invoke(cp, cases, mode, probe)
    tracked = invoke(cp, cases, mode + "-candidate") if probe == "Probe" and mode != "enabled-host" else raw
    for case, result, diagnostics in zip(cases, raw, tracked, strict=True):
        assert result[0] == "OK" and diagnostics[:2] == result[:2], (case["id"], result, diagnostics)
        actual = (tree if case["suite"] == "wpt" else tokenizer)(result[1])
        assert actual == case["expected"], (case["id"], actual, case["expected"])
        if tracked is not raw and (case["group"] == "html" or case.get("new_errors")):
            assert diagnostics[2] == expected(case), (case["id"], diagnostics[2], expected(case))
    print(probe, mode or "default", len(cases), "passed")


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Run with assertions enabled")
    cases = corpus()
    tokens = [c for c in cases if c["group"] == "html"]
    xml = [c for c in cases if c["group"] == "xml-coercion"]
    wpt = [c for c in cases if c["suite"] == "wpt"]
    static = [c for c in wpt if c["mode"] != "on"]
    enabled = [c for c in wpt if c["mode"] != "off" and not c["file"].startswith("scripted_")]
    scripts = [c for c in wpt if c["file"].startswith("scripted_")]
    assert [len(x) for x in (tokens, xml, wpt, static, enabled, scripts)] == [7046, 4, 1973, 1959, 1939, 6]
    assert [hashlib.sha256(c["src"].encode()).hexdigest() for c in scripts] == (
        root / "script-inputs.sha256").read_text().splitlines()
    with tempfile.TemporaryDirectory() as out:
        cp = classpath(out)
        subprocess.run(["javac", "-proc:none", "-encoding", "UTF-8", "-cp", cp, "-d", out,
                        "Probe.java", "ScriptProbe.java", "XmlProbe.java"], cwd=root, check=True)
        check(cp, scripts, "enabled-host")
        check(cp, tokens, "")
        check(cp, static, "")
        check(cp, enabled, "enabled")
        check(cp, xml, "", "XmlProbe")
