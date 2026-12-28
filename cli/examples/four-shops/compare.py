"""Reference consumer of skrape v1. The application owns the shopping policy."""

import argparse
import json
from pathlib import Path
import re
import subprocess
import sys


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
    response = json.loads(process.stdout)
    summary, records = response["summary"], response["results"]
    if (summary["resultVersion"] != 1 or summary["kind"] != "summary"
            or summary["exit"] != process.returncode or summary["total"] != len(TARGETS)
            or [item["source"] for item in records] != list(TARGETS)
            or any(item["run"] != summary["run"] or item["resultVersion"] != 1
                   or item["kind"] != "source" for item in records)):
        raise ValueError("inconsistent results or unexpected shop identities")
    offers = [decide(item) for item in records]
    confirmed = [item for item in offers if item["decision"] == "confirmed"]
    minimum = min((item["deliveredCents"] for item in confirmed), default=None)
    winners = [item["source"] for item in confirmed if item["deliveredCents"] == minimum]
    return {
        "run": summary["run"], "extractionExit": summary["exit"],
        "requested": {"model": "Nova X1 black 256 GB", "shopIds": TARGETS, **REQUIRED},
        "cheapestConfirmed": winners, "offers": offers,
    }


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
    except (OSError, ValueError, KeyError, TypeError, subprocess.TimeoutExpired) as error:
        print(f"Comparison unavailable ({type(error).__name__})", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2))
    if not report["cheapestConfirmed"]:
        return 4
    return 3 if any(x["decision"] == "unresolved" for x in report["offers"]) else 0


if __name__ == "__main__":
    sys.exit(main())
