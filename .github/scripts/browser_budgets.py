"""Compare two consecutive 30-round measurements on the reference Linux ARM64 host."""

import argparse
import csv
import json
import re
from collections import defaultdict
from copy import deepcopy
from datetime import datetime
from decimal import Decimal
from statistics import median

from check_reports import CASES, CASES_CSV, ENGINES, ROUNDS, check, expected_status, require

HOST = CASES_CSV.with_name("browser-comparison-host.json")
REFERENCE = ("ready", "repeatA", "repeatB", "repeatC", "repeatD", "repeatE", "repeatF")
# Nearest rank in 30 measurements, relative increase, minimum increase in ms, severity.
RULES = {"p50": (15, 10, 5, "WARNING"), "p95": (29, 20, 10, "DIAGNOSTIC")}


def unique_fields(pairs):
    # A repeated status must never replace a failed attempt with a pass.
    fields = {}
    for key, value in pairs:
        require(key not in fields, f"Duplicate JSON field {key}")
        fields[key] = value
    return fields


def invalid_number(value):
    raise ValueError(f"Invalid JSON number {value}")


def read_report(source):
    return json.load(source, object_pairs_hook=unique_fields, parse_float=Decimal, parse_constant=invalid_number)


def limits():
    # Later measurements must not move the reference.
    check([CASES_CSV])
    with CASES_CSV.open(encoding="utf-8", newline="") as source:
        for row in csv.DictReader(source):
            if row["expected"] != "pass":
                continue
            for metric, (_, percent, floor, level) in RULES.items():
                reference = median(Decimal(row[run + metric.upper() + "Ms"]) for run in REFERENCE)
                limit = reference + max(reference * percent / 100, floor)
                yield (row["engine"], row["case"], metric), reference, limit, level


def identify(host):
    # The revision and candidate libraries may differ from the reference, but not between runs.
    fixed = deepcopy(host)
    start = fixed.pop("started")
    shape = r"(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(?:\.(\d{1,9}))?Z"
    match = re.fullmatch(shape, start, re.ASCII) if isinstance(start, str) else None
    require(match, "Expected a UTC start time")
    timestamp = datetime.strptime(match[1], "%Y-%m-%dT%H:%M:%S"), (match[2] or "").ljust(9, "0")
    revision = fixed.pop("revision")
    require(isinstance(revision, str) and revision.strip(), "Missing candidate revision")
    artifacts = fixed["artifactSha256"]
    candidate = (artifacts.pop("cdp-2.0.0-SNAPSHOT.jar"), artifacts.pop("async-jvm-2.0.0-SNAPSHOT.jar"),
                 fixed["engines"]["dom"].pop("sha256"))
    for digest in candidate:
        require(isinstance(digest, str) and re.fullmatch("[a-f0-9]{64}", digest), "Missing candidate digest")
    require(fixed == json.loads(HOST.read_text(encoding="utf-8")),
            "Host, runtime, engines, fixtures or runner differ from the Linux ARM64 reference")
    return timestamp, (revision, candidate)


def schedule():
    # Match the harness rotation, including the first render and warmups.
    for phase, rounds, cases in (("first-render", [0], CASES[:1]), ("warmup", [0], CASES),
                                 ("measured", range(1, ROUNDS + 1), CASES)):
        for number in rounds:
            for index, case in enumerate(cases):
                for position in range(len(ENGINES)):
                    engine = ENGINES[(number + index + position) % len(ENGINES)]
                    yield phase, number, engine, case


def counts_match(row, **expected):
    # JSON booleans compare equal to 0 and 1 in Python.
    return all(type(row[key]) is int and row[key] == count for key, count in expected.items())


def observations(report):
    require(counts_match(report, schema=1, rounds=ROUNDS), "Expected a 30-round measurement")
    startup = report["workerStartupMs"]
    require(isinstance(startup, dict) and set(startup) == set(ENGINES)
            and all(type(t) is int and t > 0 for t in startup.values()),
            "Expected all three workers to start")
    values = defaultdict(list)
    raw = report["raw"]
    expected = list(schedule())
    require(len(raw) == len(expected), "Incomplete or repeated observations")
    for row, key in zip(raw, expected):
        phase, number, engine, case = key
        require((row["phase"], row["engine"], row["case"]) == (phase, engine, case), f"Expected {key}")
        outcome = expected_status(engine, case)
        require(row["status"] == outcome, f"{key} expected {outcome}, got {row['status']}")
        require(counts_match(row, round=number, deadlineMs=5000 if outcome == "pass" else 2000),
                f"{key} changed round or deadline")
        elapsed = row["elapsedMs"]
        require(type(elapsed) in (int, Decimal) and 0 < elapsed < Decimal("Infinity"), f"{key} invalid time")
        values[phase, engine, case].append(elapsed)

    # Recompute the rank from raw observations. Never time a partial group of successes.
    results = {}
    for summary in report["summary"]:
        key = phase, engine, case = summary["phase"], summary["engine"], summary["case"]
        times = sorted(values.pop(key))
        outcome = expected_status(engine, case)
        require(counts_match(summary, attempts=len(times), successes=len(times), failures=0, unavailable=0,
                             timeouts=0, expectedMisses=len(times) if outcome == "expected-missing" else 0,
                             expectedTimeouts=len(times) if outcome == "expected-timeout" else 0),
                f"{key} inconsistent outcomes")
        for metric, (rank, _, _, _) in RULES.items():
            value = times[rank - 1] if phase == "measured" else times[0]
            reported = summary[metric + "Ms"]
            require(type(reported) in (int, Decimal) and reported == value, f"{key} inconsistent {metric}")
            if phase == "measured" and outcome == "pass":
                results[engine, case, metric] = value
    require(not values, "Missing summary groups")
    return results


def compare(first, second):
    before = observations(first)
    after = observations(second)
    start, candidate = identify(first["host"])
    end, other = identify(second["host"])
    require(start < end and first["raw"] != second["raw"], "Supply distinct runs in chronological order")
    require(candidate == other, "Candidate revision or artifacts differ between runs")
    findings = []
    for key, reference, limit, level in limits():
        if min(before[key], after[key]) > limit:
            engine, case, metric = key
            findings.append(f"{level} {engine}/{case} {metric} · {before[key]} and {after[key]} ms "
                            f"exceed {limit} ms (reference {reference} ms)")
    return findings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reports", nargs=2, metavar="REPORT")
    args = parser.parse_args()
    try:
        reports = []
        for name in args.reports:
            with open(name, encoding="utf-8") as source:
                reports.append(read_report(source))
        findings = compare(*reports)
    except (OSError, ValueError, KeyError, TypeError, ArithmeticError, csv.Error) as error:
        parser.error(f"Cannot compare reports ({error})")
    for finding in findings:
        print(finding)
    print(f"{len(findings)} confirmed timing signals. Timings are advisory.")


if __name__ == "__main__":
    main()
