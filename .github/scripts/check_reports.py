"""Check local Markdown links and the offline Linux ARM64 comparison tables."""
import csv
import math
import os
import re
import subprocess
from itertools import product
from pathlib import Path
from string import ascii_uppercase
from urllib.parse import unquote

CASES_CSV = Path("examples/browser-poc/browser-comparison.csv")
RUNS_CSV = CASES_CSV.with_name("browser-comparison-runs.csv")
ENGINES = ("dom", "chromium", "blood")
CASES = """
    static redirect-headers script-form module-fetch click enter missing-selector
    todo-backbone todo-emberjs todo-javascript-es5 todo-javascript-es6 todo-jquery
    todo-preact todo-react todo-react-redux todo-angular todo-lit todo-svelte todo-vue
    todo-web-components
""".split()
ROUNDS = 30
RUN_FIELDS = """
    series engine workerStartupMs firstRenderMs firstStatus warmupPasses warmupFailures
    measuredPasses measuredFailures expectedTimeouts expectedMisses timeouts unavailable
    todoAttempts todoSuccesses todoP50Ms todoP95Ms samples incompleteSamples startedUtc reportSha256
""".split()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def local(path):
    return path.resolve().relative_to(Path.cwd())


def markdown(path):
    # Headings inside fenced examples are not link targets.
    text = path.read_text(encoding="utf-8")
    return re.sub(r"(?ms)^ *```[^\n]*\n.*?^ *``` *$", "", text)


def check_links(path):
    text = re.sub(r"`[^`\n]*`", "", markdown(path))
    for match in re.finditer(r"\]\(([^\s)]+)|^ *\[[^\]\n]+\]:\s+(\S+)", text, re.M):
        href = (match[1] or match[2]).strip("<>")
        if re.match(r"[\w+.-]+:|//", href) or href == "${documentation}":  # Dokka template
            continue
        name, _, fragment = href.partition("#")
        name = unquote(name.split("?")[0])
        target = local(path.parent / name) if name else path
        require(target.exists(), f"{path}: missing target {href}")
        if fragment and target.suffix == ".md":
            heads = re.findall(r"^#+ (.*)$", markdown(target), re.M)
            anchors = {re.sub(r"[^\w -]", "", h).strip().lower().replace(" ", "-") for h in heads}
            require(unquote(fragment) in anchors, f"{path}: missing heading {href}")


def table(path, fields, keys):
    remaining = set(keys)
    with local(path).open(encoding="utf-8", newline="") as source:
        rows = csv.reader(source, strict=True)
        require(next(rows, None) == fields, f"{path}: unexpected column names")
        for line, values in enumerate(rows, 2):
            location = f"{path}:{line}"
            require(len(values) == len(fields), f"{location}: wrong column count")
            key = tuple(values[:2])
            require(key in remaining, f"{location}: unknown or duplicate row {key}")
            remaining.remove(key)
            yield location, dict(zip(fields, values))
    require(not remaining, f"{path}: missing rows {sorted(remaining)}")


def case_fields(series):
    fields = ["engine", "case", "expected", "trialsPerSeries"]
    metrics = ("Passed", "P50Ms", "P95Ms", "Timeouts", "Unavailable", "MedianCpuMs", "PeakRssKiB", "PeakThreads")
    for field in metrics:
        fields.extend(run + field for run in series)
        if field in ("P50Ms", "P95Ms"):
            fields.append(field[:3].lower() + "SpreadPct")
    return fields


def expected_status(engine, case):
    if case == "missing-selector":
        return "expected-missing" if engine == "dom" else "expected-timeout"
    return "pass"


def check_cases(series):
    for where, row in table(CASES_CSV, case_fields(series), product(ENGINES, CASES)):
        expected = expected_status(row["engine"], row["case"])
        require(row["expected"] == expected and int(row["trialsPerSeries"]) == ROUNDS,
                f"{where}: wrong control or rounds")
        for run in series:
            require(int(row[run + "Passed"]) == ROUNDS and row[run + "Timeouts"] == row[run + "Unavailable"] == "0",
                    f"{where}: unexpected outcome in {run}")
            require(0 < float(row[run + "P50Ms"]) <= float(row[run + "P95Ms"]) < math.inf,
                    f"{where}: invalid percentiles in {run}")
            require(0 <= float(row[run + "MedianCpuMs"]) < math.inf and
                    min(int(row[run + metric]) for metric in ("PeakRssKiB", "PeakThreads")) > 0,
                    f"{where}: invalid resources in {run}")
        for percentile in ("P50", "P95"):
            values = [float(row[run + percentile + "Ms"]) for run in series]
            spread = (max(values) / min(values) - 1) * 100
            require(round(spread, 4) == float(row[percentile.lower() + "SpreadPct"]),
                    f"{where}: wrong {percentile} spread")


def check_runs(series):
    reports = {}
    total = ROUNDS * len(CASES)
    todo = ROUNDS * sum(case.startswith("todo-") for case in CASES)
    for where, row in table(RUNS_CSV, RUN_FIELDS, product(series, ENGINES)):
        dom = row["engine"] == "dom"
        expected = dict(warmupPasses=len(CASES), warmupFailures=0, measuredPasses=total, measuredFailures=0,
                        expectedTimeouts=0 if dom else ROUNDS, expectedMisses=ROUNDS if dom else 0,
                        timeouts=0, unavailable=0, todoAttempts=todo, todoSuccesses=todo)
        for key, count in expected.items():
            require(int(row[key]) == count, f"{where}: wrong {key}")
        require(row["firstStatus"] == "pass" and 0 < float(row["firstRenderMs"]) < math.inf and
                0 < float(row["workerStartupMs"]) < math.inf, f"{where}: invalid startup")
        require(0 < float(row["todoP50Ms"]) <= float(row["todoP95Ms"]) < math.inf and
                0 <= int(row["incompleteSamples"]) <= int(row["samples"]), f"{where}: invalid statistics")
        source = row["startedUtc"], row["reportSha256"]
        require(re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?Z", source[0]) and
                re.fullmatch("[a-f0-9]{64}", source[1]) and reports.setdefault(row["series"], source) == source,
                f"{where}: inconsistent report identity")
    require(len({sha for _, sha in reports.values()}) == len(series), f"{RUNS_CSV}: reused report")


def report_series():
    # The original three-series report predates the separate run table.
    if not RUNS_CSV.exists():
        return ["ready", "repeatA", "repeatB"]
    # Only infer the count. Both tables must match the full consecutive series.
    with local(CASES_CSV).open(encoding="utf-8", newline="") as source:
        fields = next(csv.reader(source, strict=True), [])
    count = sum(field.endswith("Passed") for field in fields)
    require(5 <= count <= len(ascii_uppercase) + 1, f"{CASES_CSV}: unexpected series count {count}")
    return ["ready", *("repeat" + letter for letter in ascii_uppercase[:count - 1])]


def check(paths):
    paths = {Path(path) for path in paths}
    for path in paths:
        if path.suffix == ".md" and local(path).exists():
            check_links(path)
    if {CASES_CSV, RUNS_CSV}.intersection(paths) and (CASES_CSV.exists() or RUNS_CSV.exists()):
        series = report_series()
        if RUNS_CSV.exists():
            check_runs(series)
        check_cases(series)


def check_repository():
    # An unchanged page can still point at a removed file or renamed heading.
    tracked = subprocess.check_output(["git", "ls-files", "-z", "--", "*.md"])
    pages = [os.fsdecode(name) for name in tracked.split(b"\0") if name]
    check([*pages, CASES_CSV, RUNS_CSV])
    print(f"Checked local links in {len(pages)} Markdown files and any browser comparison tables.")


if __name__ == "__main__":
    check_repository()
