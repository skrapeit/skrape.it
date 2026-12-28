"""Reference consumer of skrape v1. The application owns the shopping policy."""

import argparse
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys


from jsonschema import ValidationError

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "contracts"))
from skrape_wire import check_response, decode


FIXTURES = Path(__file__).with_name("fixtures")
# Independently reviewed shop identifiers for the black 256 GB Nova X1.
TARGETS = {"A": "NX1-256-BK", "B": "BLACK-256-X1", "C": "C256", "D": "D-42"}
REQUIRED = {
    "region": "DE", "currency": "EUR", "quantity": "1", "unit": "device",
    "condition": "new", "stock": "available", "terms": "public-full",
}


def cents(value):
    """Parse bounded, unsigned EUR amounts with no rounding or float conversion."""
    if not isinstance(value, str) or not re.fullmatch(r"[0-9]{1,9}(?:\.[0-9]{1,2})?", value):
        return None
    euros, _, fraction = value.partition(".")
    return int(euros) * 100 + int(fraction.ljust(2, "0"))


def money(amount):
    return f"{amount // 100}.{amount % 100:02d}"


def decide(record):
    source = record["source"]
    result = {
        "source": source, "decision": "unresolved", "rows": record["rows"],
        "evidence": [item["id"] for item in record["evidence"]],
        "diagnostics": record["diagnostics"],
    }
    if (record["status"] != "ok" or record["coverage"] != "complete"
            or record["diagnostics"] or len(record["rows"]) != 1):
        return dict(result, reason="extraction")
    row = record["rows"][0]
    expected = {"variant": TARGETS[source], **REQUIRED}
    prices = row.get("prices")
    if not isinstance(prices, list) or len(prices) != 1:
        return dict(result, reason="price-count")
    references = {f"{source}/1/{key}/1" for key in [*expected, "prices", "delivery"]}
    if record["evidenceTruncated"] or not references.issubset(result["evidence"]):
        return dict(result, reason="evidence")
    for field, required in expected.items():
        if not row.get(field):
            return dict(result, reason=field)
        if row[field] != required:
            return dict(result, decision="excluded", reason=field)
    price, delivery = cents(prices[0]), cents(row.get("delivery"))
    if price is None or delivery is None:
        return dict(result, reason="price" if price is None else "delivery")
    return dict(result, decision="confirmed", reason="matched", deliveredEUR=money(price + delivery), deliveredCents=price + delivery)


def validate(data, exit_code):
    response = decode(data)
    check_response(response, list(TARGETS))
    summary, records = response["summary"], response["results"]
    if summary["exit"] != exit_code:
        raise ValueError("exit mismatch")
    return summary, records


def verify_decision(path, report):
    with open(path, "rb", opener=lambda name, flags: os.open(name, flags | os.O_NOFOLLOW | os.O_NONBLOCK)) as file:
        info = os.fstat(file.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > 8 * 1024 * 1024:
            raise ValueError("invalid comparison file")
        saved = decode(file.read(8 * 1024 * 1024 + 1))
        if json.dumps(saved, sort_keys=True) != json.dumps(report, sort_keys=True):
            raise ValueError("policy, run or decision changed")


def compare(binary, job=FIXTURES / "job.json", *, save=None, replay=None):
    if replay is not None:
        args = ["replay", replay, "--offline"]
    else:
        args = ["run", job]
        if save is not None:
            args.extend(["--save", save, "--save-inputs"])
    process = subprocess.run([binary, *args], capture_output=True, timeout=30, stdin=subprocess.DEVNULL)
    if process.returncode not in (0, 3, 4) or not process.stdout:
        raise ValueError("skrape could not evaluate the job or verify the saved run")
    summary, records = validate(process.stdout, process.returncode)
    offers = [decide(item) for item in records]
    confirmed = [item for item in offers if item["decision"] == "confirmed"]
    minimum = min((item["deliveredCents"] for item in confirmed), default=None)
    winners = [item["source"] for item in confirmed if item["deliveredCents"] == minimum]
    report = {
        "policyVersion": 1, "run": summary["run"], "extractionExit": summary["exit"],
        "requested": {"model": "Nova X1 black 256 GB", "shopIds": TARGETS, **REQUIRED},
        "cheapestConfirmed": winners, "offers": offers,
    }
    if replay is not None:
        verify_decision(replay / "comparison.json", report)
    elif save is not None:
        with (save / "comparison.json").open("x", encoding="utf-8") as file:
            json.dump(report, file)
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--binary", default="skrape")
    parser.add_argument("--job", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--save", type=Path, help="retain the full HTML in a new private directory")
    mode.add_argument("--replay", type=Path, help="verify a previous run offline")
    args = parser.parse_args()
    if args.replay and args.job:
        parser.error("--replay takes its rules from the archive")
    try:
        report = compare(args.binary, args.job or FIXTURES / "job.json", save=args.save, replay=args.replay)
    except (OSError, ValidationError, ValueError, KeyError, TypeError, subprocess.TimeoutExpired) as error:
        print(f"Comparison unavailable ({type(error).__name__})", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2))
    if not report["cheapestConfirmed"]:
        return 4
    return 3 if any(x["decision"] == "unresolved" for x in report["offers"]) else 0


if __name__ == "__main__":
    sys.exit(main())
