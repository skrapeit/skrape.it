"""Compile a consumer with Kotlin's default checker against the staged artifacts."""

import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


repository, version = Path(sys.argv[1]).resolve(), sys.argv[2]
fixture = Path(__file__).with_name("ReturnValues.kt")
expected = {
    number: line.split("// unused ")[1].strip()
    for number, line in enumerate(fixture.read_text().splitlines(), 1)
    if "// unused " in line
}

with tempfile.TemporaryDirectory() as directory:
    project = Path(directory)
    for script in ("settings.gradle.kts", "build.gradle.kts"):
        shutil.copy(Path("docs/2.0/quickstart") / script, project)
    sources = project / "src/main/kotlin"
    sources.mkdir(parents=True)
    shutil.copy(fixture, sources)
    result = subprocess.run(
        [
            "./gradlew", "-p", directory, "compileKotlin", "--console=plain", "--no-build-cache",
            f"-PskrapeitRepository={repository}", f"-PskrapeitVersion={version}",
        ],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
    )

print(result.stdout)
result.check_returncode()
warnings = re.findall(r"ReturnValues\.kt:(\d+):\d+ Unused return value of '([^']+)'", result.stdout)
actual = {int(line): name for line, name in warnings}
if not expected or actual != expected:
    raise SystemExit(f"Expected unused results {expected}, found {actual}")
